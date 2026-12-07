package codevision.analysis;

import com.sun.source.tree.*;
import com.sun.source.util.SourcePositions;
import java.util.*;

/** Facts collected from the source code in one pass over the syntax tree. */
public final class ProgramInfo {
    public static final class Field {
        public String name, type;
        public int line;
        public boolean isStatic;
    }

    public static final class ClassInfo {
        public String name, binaryName;
        public int line;
        public boolean isPublic, isTopLevel;
        public final List<Field> fields = new ArrayList<>();
    }

    public static final class Var {
        public final String name, type;
        public final int line;
        public Var(String name, String type, int line) { this.name = name; this.type = type; this.line = line; }
    }

    public static final class Call {
        public final String name, qualifier, args;
        public final int line;
        public Call(String name, String qualifier, String args, int line) {
            this.name = name; this.qualifier = qualifier; this.args = args; this.line = line;
        }
    }

    public static final class MethodInfo {
        public String cls, name, returnType, paramText;
        public int line;
        public boolean isStatic, isConstructor;
        public MethodTree tree;
        public final List<Var> params = new ArrayList<>();
        public final List<Var> locals = new ArrayList<>();
        public final List<Call> calls = new ArrayList<>();
        public int loops, maxLoopDepth, branches, arrayCompares, selfCalls;
        public int maxLinear, maxLog;                   // deepest loop nest: linear loops / logarithmic loops
        public boolean usesMemo;

        public String key() { return cls + "." + name; }
        public String display() { return name + "(" + paramText + ")"; }
    }

    public String fileName = "Main";
    public String packageName = "";
    public String publicClass, mainClassBinary;
    public CompilationUnitTree unit;
    public SourcePositions positions;
    public String[] sourceLines = new String[0];
    public int sourceBytes;
    public final List<ClassInfo> classes = new ArrayList<>();
    public final List<MethodInfo> methods = new ArrayList<>();
    public final Set<String> names = new HashSet<>();      // identifiers declared (variables, fields)
    public final Set<String> typesUsed = new HashSet<>();  // types of declared variables / created objects
    public int loops, branches, objectsCreated, arraysCreated, arrayAccesses;

    public int lineOf(Tree t) {
        if (t == null || unit == null) return -1;
        long p = positions.getStartPosition(unit, t);
        return p < 0 ? -1 : (int) unit.getLineMap().getLineNumber(p);
    }

    public MethodInfo method(String cls, String name) {
        for (MethodInfo m : methods) if (m.cls.equals(cls) && m.name.equals(name)) return m;
        return null;
    }

    public boolean isUserClass(String simple) {
        for (ClassInfo c : classes) if (c.name.equals(simple)) return true;
        return false;
    }

    public ClassInfo classNamed(String simple) {
        for (ClassInfo c : classes) if (c.name.equals(simple)) return c;
        return null;
    }
}
