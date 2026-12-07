package codevision.runtime;

import java.util.*;

/** Dynamic call tree rebuilt from the recorded stack depth at each step (shows recursion shape). */
public final class CallTree {
    public static final class Node {
        public final String label;
        public final int firstStep;
        public final List<Node> children = new ArrayList<>();
        Node(String label, int firstStep) { this.label = label; this.firstStep = firstStep; }
    }

    public Node root;
    public int calls, maxDepth;
    public final Map<String, Integer> repeats = new TreeMap<>();

    public static CallTree build(Trace t) {
        CallTree ct = new CallTree();
        List<Node> path = new ArrayList<>();
        for (Trace.Step s : t.steps) {
            int d = s.frames.size();
            if (d == 0) continue;
            while (path.size() > d) path.remove(path.size() - 1);
            // same depth but a different callee now running -> the previous call returned and a sibling started
            if (!path.isEmpty() && path.size() == d) {
                Trace.Frame top = s.frames.get(d - 1);
                String lab = label(top);
                Node last = path.get(d - 1);
                if (d > 1 && !last.label.equals(lab) && top.method.equals(last.label.replaceAll("\\(.*", ""))) {
                    path.remove(d - 1);
                    ct.add(path, lab, s.index);
                }
            }
            while (path.size() < d) ct.add(path, label(s.frames.get(path.size())), s.index);
        }
        if (ct.root != null) ct.maxDepth = depth(ct.root);
        for (Map.Entry<String, Integer> e : new ArrayList<>(ct.repeats.entrySet())) if (e.getValue() < 2) ct.repeats.remove(e.getKey());
        return ct;
    }

    private static String label(Trace.Frame f) { return f.method + "(" + (f.args == null ? "" : f.args) + ")"; }

    private void add(List<Node> path, String label, int step) {
        Node n = new Node(label, step);
        if (path.isEmpty()) { if (root == null) root = n; else root.children.add(n); }
        else path.get(path.size() - 1).children.add(n);
        path.add(n);
        calls++;
        repeats.merge(label, 1, Integer::sum);
    }

    private static int depth(Node n) {
        int h = 0;
        for (Node c : n.children) h = Math.max(h, depth(c));
        return h + 1;
    }
}
