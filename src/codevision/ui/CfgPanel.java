package codevision.ui;

import codevision.analysis.Cfg;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.function.IntConsumer;

/** Draws a control-flow graph: layers from DFS/longest-path, loop back-edges routed on the right. */
public final class CfgPanel extends JPanel {
    private static final int W = 176, H = 40, DX = 210, DY = 86, MX = 40, MY = 30;

    private Cfg cfg;
    private final Map<Cfg.Node, Point> pos = new HashMap<>();
    private Map<Integer, Integer> lineCounts = Map.of();
    private int maxCount, currentLine = -1;
    private Cfg.Node selected;
    private IntConsumer onLine = l -> { };

    public CfgPanel() {
        setBackground(Color.WHITE);
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                for (Map.Entry<Cfg.Node, Point> en : pos.entrySet()) {
                    Point p = en.getValue();
                    if (new Rectangle(p.x - W / 2, p.y - H / 2 - 8, W, H + 16).contains(e.getPoint())) {
                        selected = en.getKey();
                        onLine.accept(selected.line);
                        repaint();
                        return;
                    }
                }
            }
        });
    }

    public void onNodeClick(IntConsumer c) { onLine = c; }

    public void setCfg(Cfg c) {
        cfg = c; selected = null;
        pos.clear();
        if (c != null) {
            Map<Integer, Integer> perLayer = new HashMap<>();
            for (Cfg.Node n : c.nodes) perLayer.merge(n.layer, 1, Integer::sum);
            int widest = perLayer.values().stream().max(Integer::compare).orElse(1);
            int layers = perLayer.keySet().stream().max(Integer::compare).orElse(0) + 1;
            for (Cfg.Node n : c.nodes) {
                int count = perLayer.get(n.layer);
                int x = MX + W / 2 + (widest - count) * DX / 2 + n.order * DX;
                pos.put(n, new Point(x, MY + H / 2 + 8 + n.layer * DY));
            }
            long backs = c.edges.stream().filter(e -> e.back).count();
            setPreferredSize(new Dimension(MX * 2 + widest * DX + (int) backs * 16 + 60, MY * 2 + layers * DY + 30));
        }
        revalidate(); repaint();
    }

    /** Executed-count per source line (from the trace): shows the path of execution as a heat map. */
    public void setLineCounts(Map<Integer, Integer> counts) {
        lineCounts = counts == null ? Map.of() : counts;
        maxCount = lineCounts.values().stream().max(Integer::compare).orElse(0);
        repaint();
    }

    public void setCurrentLine(int line) { currentLine = line; repaint(); }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (cfg == null) { g.setColor(Color.GRAY); g.drawString("Analyze a program to see its flowchart.", 20, 30); return; }
        g.setFont(getFont().deriveFont(11f));

        int maxRight = pos.values().stream().mapToInt(p -> p.x + W / 2).max().orElse(0);
        int backIdx = 0;
        for (Cfg.Edge e : cfg.edges) {
            Point a = pos.get(e.from), b = pos.get(e.to);
            if (a == null || b == null) continue;
            g.setColor(e.back ? new Color(0xD84315) : new Color(0x546E7A));
            g.setStroke(new BasicStroke(e.back ? 1.8f : 1.4f));
            Point2D tip; double ang;
            if (e.back) {
                int out = maxRight + 24 + (backIdx++) * 16;
                Path2D p = new Path2D.Double();
                p.moveTo(a.x + W / 2, a.y);
                p.lineTo(out, a.y); p.lineTo(out, b.y); p.lineTo(b.x + W / 2, b.y);
                g.draw(p);
                tip = new Point2D.Double(b.x + W / 2, b.y); ang = Math.PI;
                drawLabel(g, e.label.isEmpty() ? "repeat" : e.label, out + 4, (a.y + b.y) / 2);
            } else {
                int y1 = a.y + shapeHalf(e.from), y2 = b.y - shapeHalf(e.to);
                int mid = (y1 + y2) / 2;
                CubicCurve2D c = new CubicCurve2D.Double(a.x, y1, a.x, mid, b.x, mid, b.x, y2);
                g.draw(c);
                tip = new Point2D.Double(b.x, y2); ang = Math.PI / 2;
                if (!e.label.isEmpty()) drawLabel(g, e.label, (a.x * 3 + b.x) / 4 + 4, y1 + 14);
            }
            arrow(g, tip, ang);
        }
        for (Cfg.Node n : cfg.nodes) drawNode(g, n, pos.get(n));
    }

    private int shapeHalf(Cfg.Node n) { return n.type == Cfg.Type.DECISION ? H / 2 + 8 : H / 2; }

    private void drawLabel(Graphics2D g, String s, int x, int y) {
        Font f = g.getFont();
        g.setFont(f.deriveFont(Font.BOLD, 10.5f));
        g.setColor(new Color(0x37474F));
        g.drawString(s, x, y);
        g.setFont(f);
    }

    private void arrow(Graphics2D g, Point2D tip, double ang) {
        Path2D p = new Path2D.Double();
        p.moveTo(tip.getX(), tip.getY());
        p.lineTo(tip.getX() - 9 * Math.cos(ang - 0.4), tip.getY() - 9 * Math.sin(ang - 0.4));
        p.lineTo(tip.getX() - 9 * Math.cos(ang + 0.4), tip.getY() - 9 * Math.sin(ang + 0.4));
        p.closePath();
        g.fill(p);
    }

    private void drawNode(Graphics2D g, Cfg.Node n, Point c) {
        Color base = switch (n.type) {
            case START -> new Color(0xC8E6C9); case END -> new Color(0xFFCDD2);
            case DECISION -> new Color(0xFFF59D); default -> new Color(0xBBDEFB);
        };
        int count = lineCounts.getOrDefault(n.line, 0);
        for (Cfg.Node o : cfg.nodes)               // several boxes on one source line: keep the count on the decision / first box only
            if (o != n && o.line == n.line && o.type != Cfg.Type.START && o.type != Cfg.Type.END
                    && (o.type == Cfg.Type.DECISION || (n.type != Cfg.Type.DECISION && o.id < n.id))) { count = 0; break; }
        if (count > 0 && maxCount > 0 && n.type != Cfg.Type.START && n.type != Cfg.Type.END) {
            float t = Math.min(1f, 0.25f + 0.6f * count / maxCount);
            base = blend(base, new Color(0xFF8A65), t);
        }
        Shape s = switch (n.type) {
            case START, END -> new RoundRectangle2D.Double(c.x - W / 2.0, c.y - H / 2.0, W, H, 40, 40);
            case DECISION -> {
                Path2D d = new Path2D.Double();
                d.moveTo(c.x, c.y - H / 2.0 - 8); d.lineTo(c.x + W / 2.0, c.y);
                d.lineTo(c.x, c.y + H / 2.0 + 8); d.lineTo(c.x - W / 2.0, c.y); d.closePath();
                yield d;
            }
            default -> new RoundRectangle2D.Double(c.x - W / 2.0, c.y - H / 2.0, W, H, 8, 8);
        };
        g.setColor(base);
        g.fill(s);
        boolean current = n.line == currentLine && n.type != Cfg.Type.START && n.type != Cfg.Type.END;
        g.setColor(current ? new Color(0xD50000) : n == selected ? new Color(0x1565C0) : new Color(0x455A64));
        g.setStroke(new BasicStroke(current || n == selected ? 3f : 1.4f));
        g.draw(s);
        g.setColor(Color.BLACK);
        String t = n.text.length() > 27 ? n.text.substring(0, 25) + "..." : n.text;
        FontMetrics fm = g.getFontMetrics();
        g.drawString(t, c.x - fm.stringWidth(t) / 2, c.y + fm.getAscent() / 2 - 1);
        if (count > 0 && n.type != Cfg.Type.START && n.type != Cfg.Type.END) {
            String badge = "x" + count;
            g.setFont(g.getFont().deriveFont(Font.BOLD, 10f));
            int bw = g.getFontMetrics().stringWidth(badge) + 8;
            g.setColor(new Color(0x263238));
            g.fillRoundRect(c.x + W / 2 - bw + 2, c.y - H / 2 - 9, bw, 14, 10, 10);
            g.setColor(Color.WHITE);
            g.drawString(badge, c.x + W / 2 - bw + 6, c.y - H / 2 + 2);
            g.setFont(g.getFont().deriveFont(Font.PLAIN, 11f));
        }
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
