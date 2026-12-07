package codevision.runtime;

import com.sun.jdi.*;
import com.sun.jdi.connect.*;
import com.sun.jdi.event.*;
import com.sun.jdi.request.*;
import java.io.*;
import java.util.*;

/**
 * Executes the compiled program in a child JVM under the Java Debug Interface (JDI) and records
 * a snapshot (call stack, local variables, heap objects) every time a new source line is about to run.
 */
public final class Tracer {
    private static final int MAX_HEAP_OBJECTS = 40, MAX_ARRAY_ELEMS = 16;

    private final ProgramCompiler.Result prog;
    private final Trace trace = new Trace();

    private Tracer(ProgramCompiler.Result prog) { this.prog = prog; }

    public static Trace run(ProgramCompiler.Result prog, int maxSteps, long timeoutMs) {
        Tracer t = new Tracer(prog);
        try {
            t.execute(maxSteps, timeoutMs);
        } catch (Exception e) {
            t.trace.error += "Tracer error: " + e + "\n";
        }
        return t.trace;
    }

    private void execute(int maxSteps, long timeoutMs) throws Exception {
        LaunchingConnector lc = Bootstrap.virtualMachineManager().defaultConnector();
        Map<String, Connector.Argument> args = lc.defaultArguments();
        String dir = prog.dir.toString();
        args.get("main").setValue(prog.mainClass);
        args.get("options").setValue("-cp " + (dir.contains(" ") ? "\"" + dir + "\"" : dir) + " -Xmx128m -Xss1m");
        VirtualMachine vm = lc.launch(args);

        Process proc = vm.process();
        StringBuilder out = new StringBuilder(), err = new StringBuilder();
        Thread t1 = drain(proc.getInputStream(), out), t2 = drain(proc.getErrorStream(), err);
        proc.getOutputStream().close();                         // program sees empty stdin

        EventRequestManager erm = vm.eventRequestManager();
        MethodEntryRequest entry = erm.createMethodEntryRequest();
        entry.addClassFilter(prog.mainClass);
        entry.enable();

        long deadline = System.currentTimeMillis() + timeoutMs;
        StepRequest step = null;
        boolean running = true;
        try {
            while (running) {
                EventSet set = vm.eventQueue().remove(200);
                if (set == null) {
                    if (System.currentTimeMillis() > deadline) {
                        trace.error += "Stopped: the program ran longer than " + timeoutMs / 1000 + " seconds.\n";
                        trace.truncated = true;
                        vm.exit(1);
                        break;
                    }
                    continue;
                }
                for (Event ev : set) {
                    if (ev instanceof MethodEntryEvent me) {
                        if (step == null && me.method().name().equals("main") && me.method().isStatic()) {
                            step = erm.createStepRequest(me.thread(), StepRequest.STEP_LINE, StepRequest.STEP_INTO);
                            for (String ex : new String[]{"java.*", "javax.*", "jdk.*", "sun.*", "com.sun.*"})
                                step.addClassExclusionFilter(ex);
                            step.enable();
                            entry.disable();
                        }
                    } else if (ev instanceof StepEvent se) {
                        snapshot(se);
                        if (trace.steps.size() >= maxSteps) {
                            trace.truncated = true;
                            vm.exit(0);
                            running = false;
                        }
                    } else if (ev instanceof VMDeathEvent || ev instanceof VMDisconnectEvent) {
                        running = false;
                    }
                }
                if (running) set.resume();
            }
        } catch (VMDisconnectedException ignored) {
            // normal end of the traced program
        }
        try { proc.waitFor(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        proc.destroyForcibly();
        t1.join(500); t2.join(500);
        trace.output = out.toString();
        if (err.length() > 0) trace.error += err;
    }

    private static Thread drain(InputStream in, StringBuilder sb) {
        Thread t = new Thread(() -> {
            try (Reader r = new InputStreamReader(in)) {
                char[] buf = new char[1024];
                int n;
                while ((n = r.read(buf)) > 0) synchronized (sb) { if (sb.length() < 100_000) sb.append(buf, 0, n); }
            } catch (IOException ignored) { }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    // ------------------------------------------------------------------ snapshots
    private void snapshot(StepEvent se) throws Exception {
        ThreadReference th = se.thread();
        Trace.Step s = new Trace.Step();
        s.index = trace.steps.size();
        s.line = se.location().lineNumber();
        s.method = se.location().method().name();
        List<StackFrame> frames = th.frames();
        for (int i = frames.size() - 1; i >= 0; i--) {                  // bottom first
            StackFrame f = frames.get(i);
            if (!prog.classNames.contains(f.location().declaringType().name())) continue;
            Trace.Frame fr = new Trace.Frame();
            Method m = f.location().method();
            fr.method = m.isConstructor() ? f.location().declaringType().name().replaceAll(".*[.$]", "") + "<init>" : m.name();
            fr.line = f.location().lineNumber();
            try {
                StringBuilder a = new StringBuilder();
                for (Value av : f.getArgumentValues()) a.append(a.length() > 0 ? ", " : "").append(inline(av));
                fr.args = a.toString();
            } catch (Exception e) { fr.args = ""; }
            ObjectReference self = f.thisObject();
            if (self != null) fr.vars.add(describe("this", self.referenceType().name().replaceAll(".*[.$]", ""), self, s));
            try {
                for (LocalVariable lv : f.visibleVariables())
                    fr.vars.add(describe(lv.name(), lv.typeName().replaceAll("java\\.lang\\.|java\\.util\\.", "").replaceAll("\\w+\\$", ""), f.getValue(lv), s));
            } catch (AbsentInformationException ignored) { }
            s.frames.add(fr);
        }
        trace.maxDepth = Math.max(trace.maxDepth, s.frames.size());
        trace.steps.add(s);
    }

    private Trace.Var describe(String name, String type, Value v, Trace.Step s) {
        Trace.Var var = new Trace.Var();
        var.name = name; var.type = type;
        if (v == null) { var.value = "null"; return var; }
        if (v instanceof StringReference sr) { var.value = quote(sr.value()); return var; }
        if (v instanceof ObjectReference o && isBoxed(o)) { var.value = inline(v); return var; }
        if (v instanceof ObjectReference o) {
            var.ref = o.uniqueID();
            var.value = "@" + o.uniqueID();
            register(o, s);
            return var;
        }
        var.value = v.toString();
        return var;
    }

    private void register(ObjectReference o, Trace.Step s) {
        if (s.heap.containsKey(o.uniqueID()) || s.heap.size() >= MAX_HEAP_OBJECTS) return;
        Trace.Obj ob = new Trace.Obj();
        ob.id = o.uniqueID();
        ob.type = o.referenceType().name().replaceAll("java\\.lang\\.|java\\.util\\.", "").replaceAll("^[^$]*\\$", "");
        s.heap.put(ob.id, ob);                                          // placeholder first: breaks reference cycles
        if (o instanceof ArrayReference arr) {
            ob.array = true;
            ob.type = ((ArrayType) arr.referenceType()).componentTypeName().replaceAll("java\\.lang\\.", "") + "[" + arr.length() + "]";
            int n = Math.min(arr.length(), MAX_ARRAY_ELEMS);
            for (int i = 0; i < n; i++) ob.fields.add(describe("[" + i + "]", "", arr.getValue(i), s));
            if (arr.length() > n) { Trace.Var more = new Trace.Var(); more.name = "..."; more.type = ""; more.value = (arr.length() - n) + " more"; ob.fields.add(more); }
            return;
        }
        String full = o.referenceType().name();
        if (full.equals("java.util.ArrayList")) {
            try {
                Field fs = o.referenceType().fieldByName("size"), fd = o.referenceType().fieldByName("elementData");
                int size = ((IntegerValue) o.getValue(fs)).value();
                ArrayReference data = (ArrayReference) o.getValue(fd);
                ob.type = "ArrayList (size " + size + ")";
                for (int i = 0; i < Math.min(size, MAX_ARRAY_ELEMS); i++) ob.fields.add(describe("[" + i + "]", "", data.getValue(i), s));
            } catch (Exception ignored) { }
            return;
        }
        if (prog.classNames.contains(full)) {
            for (Field f : o.referenceType().allFields())
                if (!f.isStatic()) ob.fields.add(describe(f.name(), f.typeName().replaceAll("java\\.lang\\.|java\\.util\\.", "").replaceAll("\\w+\\$", ""), o.getValue(f), s));
        }
    }

    private static boolean isBoxed(ObjectReference o) {
        return switch (o.referenceType().name()) {
            case "java.lang.Integer", "java.lang.Long", "java.lang.Double", "java.lang.Float", "java.lang.Short",
                 "java.lang.Byte", "java.lang.Boolean", "java.lang.Character" -> true;
            default -> false;
        };
    }

    private static String inline(Value v) {
        if (v == null) return "null";
        if (v instanceof StringReference sr) return quote(sr.value());
        if (v instanceof ArrayReference ar)
            return ((ArrayType) ar.referenceType()).componentTypeName().replaceAll("java\\.lang\\.", "") + "[" + ar.length() + "]";
        if (v instanceof ObjectReference o) {
            if (isBoxed(o)) {
                Field f = o.referenceType().fieldByName("value");
                return f == null ? "?" : o.getValue(f).toString();
            }
            return o.referenceType().name().replaceAll(".*[.$]", "") + "@" + o.uniqueID();
        }
        return v.toString();
    }

    private static String quote(String s) {
        s = s.replace("\n", "\\n");
        return "\"" + (s.length() > 24 ? s.substring(0, 21) + "..." : s) + "\"";
    }
}
