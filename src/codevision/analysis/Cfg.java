package codevision.analysis;

import java.util.*;

/** Control-flow graph of one method. */
public final class Cfg {
    public enum Type { START, END, STMT, DECISION }

    public static final class Node {
        public final int id;
        public final Type type;
        public final String text;
        public final int line;
        public int layer, order;
        Node(int id, Type type, String text, int line) { this.id = id; this.type = type; this.text = text; this.line = line; }
    }

    public static final class Edge {
        public final Node from, to;
        public final String label;
        public boolean back;
        Edge(Node from, Node to, String label) { this.from = from; this.to = to; this.label = label; }
    }

    public final String method;
    public final List<Node> nodes = new ArrayList<>();
    public final List<Edge> edges = new ArrayList<>();
    public Node start, end;

    Cfg(String method) { this.method = method; }

    Node node(Type t, String text, int line) {
        Node n = new Node(nodes.size(), t, text, line);
        nodes.add(n);
        return n;
    }

    void edge(Node a, Node b, String label) { edges.add(new Edge(a, b, label)); }

    /** Removes unreachable nodes (BFS), marks back edges (DFS) and assigns layers (longest path). */
    void finish() {
        Map<Node, List<Edge>> out = new HashMap<>();
        for (Node n : nodes) out.put(n, new ArrayList<>());
        for (Edge e : edges) out.get(e.from).add(e);

        Set<Node> reach = new HashSet<>();
        Deque<Node> q = new ArrayDeque<>(List.of(start));
        reach.add(start);
        while (!q.isEmpty()) for (Edge e : out.get(q.poll())) if (reach.add(e.to)) q.add(e.to);
        nodes.removeIf(n -> !reach.contains(n));
        edges.removeIf(e -> !reach.contains(e.from) || !reach.contains(e.to));

        // DFS: edges that point to a node still on the DFS stack are loop back-edges.
        Set<Node> seen = new HashSet<>(), onPath = new HashSet<>();
        List<Node> post = new ArrayList<>();
        dfs(start, out, seen, onPath, post);
        Collections.reverse(post);                       // topological order of the DAG without back edges
        for (Node n : nodes) n.layer = 0;
        for (Node n : post)
            for (Edge e : out.get(n))
                if (!e.back) e.to.layer = Math.max(e.to.layer, n.layer + 1);
        int maxLayer = 0;
        for (Node n : nodes) maxLayer = Math.max(maxLayer, n.layer);
        end.layer = maxLayer;                            // END always at the bottom
        Map<Integer, Integer> counts = new HashMap<>();
        for (Node n : nodes) n.order = counts.merge(n.layer, 1, Integer::sum) - 1;
    }

    private void dfs(Node n, Map<Node, List<Edge>> out, Set<Node> seen, Set<Node> onPath, List<Node> post) {
        seen.add(n); onPath.add(n);
        for (Edge e : out.get(n)) {
            if (onPath.contains(e.to)) e.back = true;
            else if (!seen.contains(e.to)) dfs(e.to, out, seen, onPath, post);
        }
        onPath.remove(n);
        post.add(n);
    }

    public String toMermaid() {
        StringBuilder sb = new StringBuilder("flowchart TD\n");
        for (Node n : nodes) {
            String t = n.text.replace("\"", "'");
            switch (n.type) {
                case DECISION -> sb.append("  N").append(n.id).append("{\"").append(t).append("\"}\n");
                case START, END -> sb.append("  N").append(n.id).append("([\"").append(t).append("\"])\n");
                default -> sb.append("  N").append(n.id).append("[\"").append(t).append("\"]\n");
            }
        }
        for (Edge e : edges) {
            sb.append("  N").append(e.from.id);
            sb.append(e.label.isEmpty() ? " --> " : " -->|" + e.label + "| ");
            sb.append("N").append(e.to.id).append('\n');
        }
        return sb.toString();
    }
}
