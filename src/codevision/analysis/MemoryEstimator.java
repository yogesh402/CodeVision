package codevision.analysis;

import com.sun.source.tree.*;
import com.sun.source.util.TreeScanner;
import java.util.*;

/**
 * Static (compile-time) memory model of the program, using HotSpot-like sizes
 * (64-bit JVM, compressed object pointers: 12-byte object header, 16-byte array header,
 * 4-byte references, 8-byte object alignment). These numbers are an ESTIMATE; the measured
 * values come from the runtime profiler.
 */
public final class MemoryEstimator {
    public record Item(int line, String region, String what, long bytes, boolean exact, String note) {}

    public static final class Report {
        public final List<Item> items = new ArrayList<>();
        public long stackBytes, heapBytes;
        public final List<String> notes = new ArrayList<>();
    }

    static long align8(long n) { return (n + 7) / 8 * 8; }

    static int sizeOf(String type) {
        return switch (type.trim()) {
            case "byte", "boolean" -> 1;
            case "short", "char" -> 2;
            case "int", "float" -> 4;
            case "long", "double" -> 8;
            default -> 4;                       // compressed reference
        };
    }

    static int slotBytes(String type) {
        String t = type.trim();
        return (t.equals("long") || t.equals("double")) ? 8 : 4;   // JVM local-variable slots are 4 bytes; long/double use two
    }

    public static Report estimate(ProgramInfo info) {
        Report r = new Report();
        Set<String> strings = new HashSet<>();
        for (ProgramInfo.MethodInfo m : info.methods) {
            long frame = 0;
            if (!m.isStatic) {
                frame += 4;
                r.items.add(new Item(m.line, "STACK", m.display() + " : this", 4, true, "reference to the current object"));
            }
            for (ProgramInfo.Var p : m.params) {
                int b = slotBytes(p.type);
                frame += b;
                r.items.add(new Item(p.line, "STACK", m.display() + " : param " + p.type + " " + p.name, b, true, isPrim(p.type) ? "primitive slot" : "reference slot (object is on the heap)"));
            }
            for (ProgramInfo.Var l : m.locals) {
                int b = slotBytes(l.type);
                frame += b;
                r.items.add(new Item(l.line, "STACK", m.display() + " : local " + l.type + " " + l.name, b, true, isPrim(l.type) ? "primitive slot" : "reference slot (object is on the heap)"));
            }
            r.stackBytes += frame;
            r.items.add(new Item(m.line, "FRAME", m.display() + " : total frame (variables only)", frame, true, "paid on every call; recursion multiplies it by the depth"));
            if (m.tree.getBody() != null) new Alloc(info, r, strings, m).scan(m.tree.getBody(), null);
        }
        for (ProgramInfo.ClassInfo c : info.classes) {
            if (c.name.isEmpty()) continue;
            long inst = instanceSize(info, c.name);
            r.items.add(new Item(c.line, "CLASS", "one instance of " + c.name, inst, true,
                    "12-byte header + " + c.fields.stream().filter(f -> !f.isStatic).count() + " field(s), rounded to 8 bytes"));
        }
        r.notes.add("Sizes assume a 64-bit HotSpot JVM with compressed references. Real size can differ by JVM and flags.");
        r.notes.add("Heap items count each allocation site once; a `new` inside a loop or recursion allocates repeatedly.");
        r.notes.add("Stack figures are logical local-variable slots (4 bytes each); real frames also hold bookkeeping data.");
        return r;
    }

    static boolean isPrim(String t) {
        return Set.of("byte", "short", "char", "int", "long", "float", "double", "boolean").contains(t.trim());
    }

    static long instanceSize(ProgramInfo info, String cls) {
        ProgramInfo.ClassInfo c = info.classNamed(cls);
        if (c == null) return 16;
        long n = 12;
        for (ProgramInfo.Field f : c.fields) if (!f.isStatic) n += sizeOf(f.type.contains("[") ? "ref" : f.type);
        return align8(n);
    }

    private static final class Alloc extends TreeScanner<Void, Void> {
        final ProgramInfo info; final Report r; final Set<String> strings; final ProgramInfo.MethodInfo m;
        Alloc(ProgramInfo info, Report r, Set<String> strings, ProgramInfo.MethodInfo m) { this.info = info; this.r = r; this.strings = strings; this.m = m; }

        @Override public Void visitNewClass(NewClassTree n, Void v) {
            String type = SourceParser.baseType(n.getIdentifier().toString());
            int line = info.lineOf(n);
            if (info.isUserClass(type)) {
                long b = instanceSize(info, type);
                r.heapBytes += b;
                r.items.add(new Item(line, "HEAP", "new " + type + "()", b, true, "object header + fields (from your class)"));
            } else {
                long b = switch (type) {
                    case "ArrayList" -> 24; case "LinkedList" -> 32; case "HashMap" -> 48; case "HashSet" -> 16;
                    case "StringBuilder" -> 24; case "Object" -> 16; case "String" -> 24; default -> 16;
                };
                r.heapBytes += b;
                r.items.add(new Item(line, "HEAP", "new " + type + "()", b, false,
                        "library class; this is only the object itself, its internal arrays are extra"));
            }
            return super.visitNewClass(n, v);
        }

        @Override public Void visitNewArray(NewArrayTree n, Void v) {
            int line = info.lineOf(n);
            String elem = n.getType() == null ? "?" : n.getType().toString();
            int extraDims = (elem.length() - elem.replace("[", "").length());
            String base = elem.replace("[]", "").trim();
            if (n.getType() == null) {            // nested initializer like {1,2} inside {{1,2},{3}}
                return super.visitNewArray(n, v);
            }
            List<Long> dims = new ArrayList<>();
            boolean known = true;
            for (ExpressionTree d : n.getDimensions()) {
                if (d instanceof LiteralTree lt && lt.getValue() instanceof Number num) dims.add(num.longValue());
                else { known = false; dims.add(-1L); }
            }
            long bytes; String note;
            if (n.getDimensions().isEmpty() && n.getInitializers() != null) {
                int len = n.getInitializers().size();
                bytes = align8(16 + (long) len * sizeOf(extraDims > 0 ? "ref" : base));
                note = "16-byte header + " + len + " x " + sizeOf(extraDims > 0 ? "ref" : base) + " bytes";
                if (extraDims > 0) { known = false; note += " (outer array only; inner arrays extra)"; }
            } else {
                int depth = dims.size() + extraDims;
                if (known) {
                    bytes = arr(dims, 0, depth, base);
                    note = "16-byte header per array + elements, rounded to 8";
                } else {
                    bytes = 16;
                    String sz = sizeOf(depth > 1 ? "ref" : base) + "";
                    note = "size depends on input: 16 + n x " + sz + " bytes (shown: header only)";
                }
            }
            r.heapBytes += bytes;
            r.items.add(new Item(line, "HEAP", "new " + base + "[]".repeat(Math.max(1, dims.size() + extraDims)), bytes, known, note));
            return super.visitNewArray(n, v);
        }

        long arr(List<Long> dims, int idx, int depth, String base) {
            long len = dims.get(idx);
            boolean leaf = idx == depth - 1;
            long self = align8(16 + len * (leaf ? sizeOf(base) : 4));
            if (!leaf && idx + 1 < dims.size()) self += len * arr(dims, idx + 1, depth, base);
            return self;
        }

        @Override public Void visitLiteral(LiteralTree n, Void v) {
            if (n.getValue() instanceof String s && strings.add(s)) {
                long b = 24 + align8(16 + s.length());
                r.heapBytes += b;
                r.items.add(new Item(info.lineOf(n), "HEAP", "string literal \"" + (s.length() > 18 ? s.substring(0, 15) + "..." : s) + "\"", b, true,
                        "String object (24) + byte[] (16 + length); interned once in the string pool"));
            }
            return null;
        }
    }
}
