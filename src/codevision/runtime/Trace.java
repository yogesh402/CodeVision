package codevision.runtime;

import java.util.*;

/** Recorded execution: one Step per executed source line, each with the stack and heap at that moment. */
public final class Trace {
    public static final class Var {
        public String name, type, value;
        public long ref = -1;                 // id of the heap object this variable points to, or -1
    }

    public static final class Frame {
        public String method, args;
        public int line;
        public final List<Var> vars = new ArrayList<>();
    }

    public static final class Obj {
        public long id;
        public String type;
        public boolean array;
        public final List<Var> fields = new ArrayList<>();
    }

    public static final class Step {
        public int index, line;
        public String method;
        public final List<Frame> frames = new ArrayList<>();      // bottom (main) first
        public final Map<Long, Obj> heap = new LinkedHashMap<>();
    }

    public final List<Step> steps = new ArrayList<>();
    public String output = "", error = "";
    public boolean truncated;
    public int maxDepth;
}
