package codevision.analysis;

import java.util.*;

/**
 * Method call graph. Uses Tarjan's strongly-connected-components algorithm to find recursion
 * (direct and mutual) and a topological order of the condensed graph (callers before callees).
 */
public final class CallGraph {
    public final List<String> nodes = new ArrayList<>();
    public final Map<String, Set<String>> edges = new LinkedHashMap<>();
    public final List<List<String>> sccs = new ArrayList<>();
    public final Set<String> recursive = new LinkedHashSet<>();
    public final List<List<String>> topoOrder = new ArrayList<>();

    public static CallGraph build(ProgramInfo info) {
        CallGraph g = new CallGraph();
        for (ProgramInfo.MethodInfo m : info.methods) {
            g.nodes.add(m.key());
            g.edges.put(m.key(), new LinkedHashSet<>());
        }
        for (ProgramInfo.MethodInfo m : info.methods) {
            for (ProgramInfo.Call c : m.calls) {
                for (ProgramInfo.MethodInfo target : info.methods) {
                    if (!target.name.equals(c.name)) continue;
                    boolean sameClassCall = c.qualifier == null || c.qualifier.equals("this");
                    boolean named = c.qualifier != null && c.qualifier.equals(target.cls);
                    boolean objectCall = c.qualifier != null && !info.isUserClass(c.qualifier);
                    if ((sameClassCall && target.cls.equals(m.cls)) || named || objectCall)
                        g.edges.get(m.key()).add(target.key());
                }
            }
        }
        g.tarjan();
        return g;
    }

    // --- Tarjan's SCC algorithm
    private int counter;
    private final Map<String, Integer> index = new HashMap<>(), low = new HashMap<>();
    private final Deque<String> stack = new ArrayDeque<>();
    private final Set<String> onStack = new HashSet<>();

    private void tarjan() {
        for (String n : nodes) if (!index.containsKey(n)) strong(n);
        for (List<String> scc : sccs) {
            if (scc.size() > 1) recursive.addAll(scc);
            else if (edges.get(scc.get(0)).contains(scc.get(0))) recursive.add(scc.get(0));
        }
        // Tarjan emits SCCs callee-first; reversing gives a topological order (callers first).
        for (int i = sccs.size() - 1; i >= 0; i--) topoOrder.add(sccs.get(i));
    }

    private void strong(String v) {
        index.put(v, counter); low.put(v, counter); counter++;
        stack.push(v); onStack.add(v);
        for (String w : edges.get(v)) {
            if (!index.containsKey(w)) {
                strong(w);
                low.put(v, Math.min(low.get(v), low.get(w)));
            } else if (onStack.contains(w)) {
                low.put(v, Math.min(low.get(v), index.get(w)));
            }
        }
        if (low.get(v).equals(index.get(v))) {
            List<String> scc = new ArrayList<>();
            String w;
            do { w = stack.pop(); onStack.remove(w); scc.add(w); } while (!w.equals(v));
            Collections.reverse(scc);
            sccs.add(scc);
        }
    }
}
