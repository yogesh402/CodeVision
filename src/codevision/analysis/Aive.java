package codevision.analysis;

import java.util.*;

/**
 * AIVE - Adaptive Intelligent Visualization Engine.
 * Inspects the structure of the program (recursion, loops, arrays, self-referential classes, graph/DP naming
 * patterns...) and decides which explanation views are the most useful, ranked by score.
 */
public final class Aive {
    public record Recommendation(String view, int score, String reason, String tab) {}

    public static List<Recommendation> recommend(ProgramInfo info, CallGraph cg) {
        List<Recommendation> r = new ArrayList<>();

        if (!cg.recursive.isEmpty())
            r.add(new Recommendation("Recursion call tree", 95,
                    "Recursive method(s) " + cg.recursive + " found by Tarjan's SCC analysis. A call tree shows how calls nest and which subproblems repeat.", "Call Tree"));

        for (ProgramInfo.ClassInfo c : info.classes) {
            long self = c.fields.stream().filter(f -> !f.isStatic && SourceParserBase.base(f.type).equals(c.name)).count();
            if (self == 1)
                r.add(new Recommendation("Linked-structure diagram", 90, "Class " + c.name + " has a field of its own type: a linked list / chain of nodes. Heap view draws the reference arrows.", "Execution Trace"));
            else if (self >= 2)
                r.add(new Recommendation("Tree diagram", 90, "Class " + c.name + " has " + self + " fields of its own type: a binary tree node. Heap view draws the tree.", "Execution Trace"));
        }

        boolean sorting = info.methods.stream().anyMatch(m -> m.arrayCompares > 0 && m.maxLoopDepth >= 1 && m.locals.size() + m.params.size() > 0)
                && info.arrayAccesses >= 4;
        if (sorting)
            r.add(new Recommendation("Sorting / array-scan trace", 85,
                    "Array elements are compared inside loops. Step through to watch elements move; the array is drawn on the heap.", "Execution Trace"));

        boolean graph = info.names.stream().anyMatch(n -> n.toLowerCase().matches(".*(adj|graph|visited|neighbor|edges).*"));
        if (graph)
            r.add(new Recommendation("Graph traversal view", 80, "Names like adjacency/visited suggest a graph algorithm (BFS/DFS). Track the visited set and queue/stack contents in the trace.", "Execution Trace"));

        boolean dp = info.names.stream().anyMatch(n -> n.toLowerCase().matches("dp|memo|table|cache"));
        if (dp)
            r.add(new Recommendation("DP table filling", 78, "A dp/memo structure was found. Step through to watch the table fill and reuse earlier answers.", "Execution Trace"));

        if (info.methods.stream().anyMatch(m -> m.maxLoopDepth >= 2))
            r.add(new Recommendation("Nested-loop iteration tracking", 80, "Nested loops detected (depth " + info.methods.stream().mapToInt(m -> m.maxLoopDepth).max().orElse(0) + "). The trace shows the loop variables changing each pass.", "Execution Trace"));
        else if (info.loops > 0)
            r.add(new Recommendation("Loop execution flow", 60, info.loops + " loop(s). The flowchart shows the back-edge that repeats the body.", "Flowchart"));

        if (info.branches > 0)
            r.add(new Recommendation("Branch-path flowchart", 55, info.branches + " decision(s). The flowchart shows both outcomes of each condition.", "Flowchart"));

        long userObjs = info.typesUsed.stream().filter(info::isUserClass).count();
        if (info.objectsCreated > 0 && userObjs > 0)
            r.add(new Recommendation("Heap object graph", 75, "Objects of your own classes are created with `new`. The trace shows references on the stack pointing to objects on the heap.", "Execution Trace"));

        if (info.arraysCreated > 0)
            r.add(new Recommendation("Array memory layout", 70, info.arraysCreated + " array allocation(s). The Memory tab lists their byte cost.", "Memory"));

        if (info.methods.size() > 1)
            r.add(new Recommendation("Call graph", 50, info.methods.size() + " methods. The call graph shows who calls whom and the topological order of calls.", "Call Graph"));

        r.add(new Recommendation("AST + line-by-line explanation", 30, "Always available: the syntax tree and a sentence for every statement.", "AST Tree"));
        r.sort(Comparator.comparingInt(Recommendation::score).reversed());
        return r;
    }

    private static final class SourceParserBase {
        static String base(String t) {
            int i = t.indexOf('<');
            if (i >= 0) t = t.substring(0, i);
            return t.replace("[]", "").trim();
        }
    }
}
