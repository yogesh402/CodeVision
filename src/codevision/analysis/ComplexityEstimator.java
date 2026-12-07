package codevision.analysis;

import java.util.*;

/** Heuristic time/space complexity estimation from loop nesting and recursion shape. */
public final class ComplexityEstimator {
    public record MethodComplexity(String method, String time, String space, String reason, int rank) {}

    public static final class Report {
        public final List<MethodComplexity> methods = new ArrayList<>();
        public String overallTime = "O(1)", overallSpace = "O(1)";
        public final List<String> notes = new ArrayList<>();
    }

    public static Report estimate(ProgramInfo info, CallGraph cg) {
        Report r = new Report();
        int bestRank = -1, bestSpace = -1;
        for (ProgramInfo.MethodInfo m : info.methods) {
            int p = m.maxLinear, q = m.maxLog;
            boolean exp = false;
            StringBuilder why = new StringBuilder();
            if (m.maxLinear + m.maxLog > 0)
                why.append("loop nest: ").append(m.maxLinear).append(" linear and ").append(m.maxLog).append(" logarithmic loop(s). ");
            boolean rec = cg.recursive.contains(m.key());
            boolean halving = false;
            for (ProgramInfo.Call c : m.calls)
                if (c.name.equals(m.name) && (c.args.contains("/ 2") || c.args.contains(">> 1") || c.args.contains("mid")))
                    halving = true;
            int spaceRank = 0;                                    // 0:O(1) 1:O(log n) 2:O(n) 3:O(n^2)
            if (rec) {
                if (m.selfCalls >= 2 && m.usesMemo) { p += 1; why.append("recursive with memoization table -> each subproblem solved once. "); spaceRank = 2; }
                else if (m.selfCalls >= 2 && halving) { p += 1; q += 1; why.append("divide and conquer (" + m.selfCalls + " calls on halves) -> n log n. "); spaceRank = 2; }
                else if (m.selfCalls >= 2) { exp = true; why.append(m.selfCalls + " recursive calls per call, problem shrinks slowly -> exponential. "); spaceRank = 2; }
                else if (halving) { q += 1; why.append("single recursive call on half the input -> log n. "); spaceRank = 1; }
                else { p += 1; why.append("single recursive call, depth grows linearly. "); spaceRank = 2; }
            }
            for (ProgramInfo.Var l : m.locals) {
                if (l.type.contains("[][]") && !constantAlloc(info, l)) spaceRank = Math.max(spaceRank, 3);
                else if (l.type.contains("[]") && !constantAlloc(info, l)) spaceRank = Math.max(spaceRank, 2);
                if (l.type.matches("(List|ArrayList|Map|HashMap|Set|HashSet|Deque|Queue|Stack).*")) spaceRank = Math.max(spaceRank, 2);
            }
            String time = fmt(p, q, exp);
            String space = new String[]{"O(1)", "O(log n)", "O(n)", "O(n^2)"}[spaceRank];
            if (why.length() == 0) why.append("no loops or recursion: constant work. ");
            int rank = exp ? 10_000 : p * 100 + q * 10;
            r.methods.add(new MethodComplexity(m.display(), time, space, why.toString().trim(), rank));
            if (rank > bestRank) { bestRank = rank; r.overallTime = time; }
            if (spaceRank > bestSpace) { bestSpace = spaceRank; r.overallSpace = space; }
        }
        r.notes.add("Estimates are heuristic: n is the input size implied by loop bounds, array lengths or recursion parameters.");
        r.notes.add("They show the growth shape, not exact operation counts. Use the Execution Trace step count for real numbers.");
        return r;
    }

    private static boolean constantAlloc(ProgramInfo info, ProgramInfo.Var v) {
        // An array whose declaration line has only numeric literals in brackets (or an initializer list) is fixed-size.
        String src = v.line >= 1 && v.line <= info.sourceLines.length ? info.sourceLines[v.line - 1] : "";
        return src.matches(".*new\\s+\\w+(\\[\\s*\\d+\\s*\\])+.*") || src.contains("{");
    }

    static String fmt(int p, int q, boolean exp) {
        if (exp) return "O(2^n)";
        if (p == 0 && q == 0) return "O(1)";
        StringBuilder sb = new StringBuilder("O(");
        if (p > 0) sb.append(p == 1 ? "n" : "n^" + p);
        if (q > 0) { if (p > 0) sb.append(" "); sb.append(q == 1 ? "log n" : "(log n)^" + q); }
        return sb.append(")").toString();
    }
}
