package codevision.ui;

import codevision.runtime.Trace;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/** Draws the call stack (left) and the heap (right) of one execution step, with reference arrows. */
public final class StackHeapPanel extends JPanel {
    private static final int ROW = 20, PAD = 8, STACK_X = 24, STACK_W = 300, HEAP_X = 440, HEAP_W = 260, TOP = 44, COL_GAP = 90;

    private record Box(Rectangle r, String title, List<Trace.Var> vars, boolean current, String keyPrefix) {}
    private record Link(Point from, long target, int fromCol) {}   // fromCol = -1 for a stack variable

    private Trace.Step step, prev;
    private final List<Box> frameBoxes = new ArrayList<>();
    private final List<Box> objBoxes = new ArrayList<>();
    private final Map<Long, Rectangle> objRect = new HashMap<>();
    private final Map<Long, Integer> objCol = new HashMap<>();
    private final List<Link> links = new ArrayList<>();
    private final Map<String, String> prevVals = new HashMap<>();

    public StackHeapPanel() { setBackground(Color.WHITE); }

    public void setStep(Trace.Step s, Trace.Step previous) {
        step = s; prev = previous;
        layoutAll();
        revalidate(); repaint();
    }

    private static String frameKey(int depth, Trace.Frame f) { return "f" + depth + ":" + f.method + ":"; }

    private void layoutAll() {
        frameBoxes.clear(); objBoxes.clear(); objRect.clear(); objCol.clear(); links.clear(); prevVals.clear();
        if (step == null) return;
        if (prev != null) {
            for (int i = 0; i < prev.frames.size(); i++)
                for (Trace.Var v : prev.frames.get(i).vars) prevVals.put(frameKey(i, prev.frames.get(i)) + v.name, v.value);
            for (Trace.Obj o : prev.heap.values())
                for (Trace.Var v : o.fields) prevVals.put("o" + o.id + ":" + v.name, v.value);
        }
        int y = TOP;
        for (int i = 0; i < step.frames.size(); i++) {
            Trace.Frame f = step.frames.get(i);
            int h = 28 + Math.max(1, f.vars.size()) * ROW + PAD;
            Rectangle r = new Rectangle(STACK_X, y, STACK_W, h);
            frameBoxes.add(new Box(r, f.method + "(" + (f.args == null ? "" : f.args) + ")   line " + f.line, f.vars, i == step.frames.size() - 1, frameKey(i, f)));
            for (int k = 0; k < f.vars.size(); k++)
                if (f.vars.get(k).ref >= 0) links.add(new Link(new Point(r.x + r.width, r.y + 28 + k * ROW + ROW / 2), f.vars.get(k).ref, -1));
            y += h + 14;
        }
        // Heap columns: objects pointed to by stack variables are column 0; objects reachable only through
        // other objects go one column to the right per hop. Chains and trees then read left to right.
        Map<Long, Integer> col = new HashMap<>();
        Deque<Long> queue = new ArrayDeque<>();
        for (Trace.Frame f : step.frames)
            for (Trace.Var v : f.vars)
                if (v.ref >= 0 && step.heap.containsKey(v.ref) && col.putIfAbsent(v.ref, 0) == null) queue.add(v.ref);
        while (!queue.isEmpty()) {
            long id = queue.poll();
            for (Trace.Var v : step.heap.get(id).fields)
                if (v.ref >= 0 && step.heap.containsKey(v.ref) && col.putIfAbsent(v.ref, col.get(id) + 1) == null) queue.add(v.ref);
        }
        int maxCol = 0;
        for (Trace.Obj o : step.heap.values()) { col.putIfAbsent(o.id, 0); maxCol = Math.max(maxCol, col.get(o.id)); }
        int[] colY = new int[maxCol + 1];
        Arrays.fill(colY, TOP);
        int bottom = y;
        for (Trace.Obj o : step.heap.values()) {
            int c = col.get(o.id), h = 28 + Math.max(1, o.fields.size()) * ROW + PAD;
            Rectangle r = new Rectangle(HEAP_X + c * (HEAP_W + COL_GAP), colY[c], HEAP_W, h);
            objBoxes.add(new Box(r, o.type + "   @" + o.id, o.fields, false, "o" + o.id + ":"));
            objRect.put(o.id, r);
            objCol.put(o.id, c);
            for (int k = 0; k < o.fields.size(); k++)
                if (o.fields.get(k).ref >= 0) links.add(new Link(new Point(r.x + r.width, r.y + 28 + k * ROW + ROW / 2), o.fields.get(k).ref, c));
            colY[c] += h + 14;
            bottom = Math.max(bottom, colY[c]);
        }
        setPreferredSize(new Dimension(HEAP_X + (maxCol + 1) * (HEAP_W + COL_GAP) + 40, bottom + 20));
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12), bold = mono.deriveFont(Font.BOLD);
        g.setFont(bold.deriveFont(14f));
        g.setColor(new Color(0x37474F));
        g.drawString("STACK  (one frame per active method call)", STACK_X, 26);
        g.drawString("HEAP  (objects and arrays)", HEAP_X, 26);
        if (step == null) {
            g.setFont(mono); g.setColor(Color.GRAY);
            g.drawString("Run & Trace to record execution.", STACK_X, 60);
            return;
        }
        for (Box b : frameBoxes) drawBox(g, b, mono, bold, b.current() ? new Color(0xFFF3E0) : new Color(0xECEFF1), b.current() ? new Color(0xEF6C00) : new Color(0x607D8B));
        for (Box b : objBoxes) drawBox(g, b, mono, bold, new Color(0xE8F5E9), new Color(0x2E7D32));
        g.setStroke(new BasicStroke(1.6f));
        g.setColor(new Color(0x1565C0));
        int heapLink = 0;
        for (Link l : links) {
            Rectangle t = objRect.get(l.target());
            if (t == null) continue;
            int tc = objCol.getOrDefault(l.target(), 0);
            if (l.fromCol() < 0 || tc > l.fromCol()) {                       // forward arrow: right edge -> left edge of target
                Point2D to = new Point2D.Double(t.x, t.y + 14);
                double dx = Math.max(30, (to.getX() - l.from().x) / 2);
                g.draw(new CubicCurve2D.Double(l.from().x, l.from().y, l.from().x + dx, l.from().y, to.getX() - dx, to.getY(), to.getX(), to.getY()));
                arrow(g, to, 0);
            } else {                                                          // back / same-column reference: loop around the right side
                int out = 36 + (heapLink++ % 3) * 12;
                Point2D to = new Point2D.Double(t.x + t.width, t.y + 14);
                g.draw(new CubicCurve2D.Double(l.from().x, l.from().y, l.from().x + out, l.from().y, to.getX() + out, to.getY(), to.getX(), to.getY()));
                arrow(g, to, Math.PI);
            }
        }
    }

    private void drawBox(Graphics2D g, Box b, Font mono, Font bold, Color fill, Color edge) {
        Rectangle r = b.r();
        g.setColor(fill);
        g.fillRoundRect(r.x, r.y, r.width, r.height, 12, 12);
        g.setColor(edge);
        g.setStroke(new BasicStroke(b.current() ? 2.5f : 1.4f));
        g.drawRoundRect(r.x, r.y, r.width, r.height, 12, 12);
        g.setFont(bold);
        g.setColor(Color.BLACK);
        g.drawString(clip(b.title(), 40), r.x + 8, r.y + 18);
        g.setFont(mono);
        if (b.vars().isEmpty()) { g.setColor(Color.GRAY); g.drawString("(empty)", r.x + 10, r.y + 28 + 14); return; }
        for (int k = 0; k < b.vars().size(); k++) {
            Trace.Var v = b.vars().get(k);
            int ry = r.y + 28 + k * ROW;
            String old = prevVals.get(b.keyPrefix() + v.name);
            boolean changed = old != null && !old.equals(v.value), isNew = prev != null && old == null;
            if (changed || isNew) {
                g.setColor(changed ? new Color(0xFFCC80) : new Color(0xC5E1A5));
                g.fillRoundRect(r.x + 4, ry, r.width - 8, ROW - 2, 6, 6);
            }
            g.setColor(Color.BLACK);
            String txt = v.ref >= 0 ? v.name + (v.type.isEmpty() ? "" : " : " + v.type) : v.name + (v.type.isEmpty() ? "" : " : " + v.type) + " = " + v.value;
            g.drawString(clip(txt, 38), r.x + 10, ry + ROW - 6);
            if (v.ref >= 0) {
                g.setColor(new Color(0x1565C0));
                g.fillOval(r.x + r.width - 14, ry + 5, 9, 9);
            }
        }
    }

    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n - 1) + "…" : s; }

    private void arrow(Graphics2D g, Point2D tip, double ang) {
        Path2D p = new Path2D.Double();
        p.moveTo(tip.getX(), tip.getY());
        p.lineTo(tip.getX() - 9 * Math.cos(ang - 0.4), tip.getY() - 9 * Math.sin(ang - 0.4));
        p.lineTo(tip.getX() - 9 * Math.cos(ang + 0.4), tip.getY() - 9 * Math.sin(ang + 0.4));
        p.closePath();
        g.fill(p);
    }
}
