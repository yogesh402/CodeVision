package codevision.ui;

import codevision.analysis.CallGraph;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/** Draws the method call graph on a circle; recursive methods are highlighted. */
public final class GraphPanel extends JPanel {
    private CallGraph g;

    public GraphPanel() { setBackground(Color.WHITE); setPreferredSize(new Dimension(520, 420)); }

    public void setGraph(CallGraph g) { this.g = g; repaint(); }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g2 = (Graphics2D) g0;
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (g == null || g.nodes.isEmpty()) { g2.setColor(Color.GRAY); g2.drawString("No methods.", 20, 30); return; }
        int n = g.nodes.size(), cx = getWidth() / 2, cy = getHeight() / 2;
        double r = Math.max(40, Math.min(getWidth(), getHeight()) / 2.0 - 70);
        Map<String, Point2D> p = new HashMap<>();
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + 2 * Math.PI * i / n;
            p.put(g.nodes.get(i), n == 1 ? new Point2D.Double(cx, cy) : new Point2D.Double(cx + r * Math.cos(a), cy + r * Math.sin(a)));
        }
        g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
        for (Map.Entry<String, Set<String>> e : g.edges.entrySet()) {
            Point2D a = p.get(e.getKey());
            for (String t : e.getValue()) {
                Point2D b = p.get(t);
                g2.setColor(g.recursive.contains(e.getKey()) && g.recursive.contains(t) ? new Color(0xD84315) : new Color(0x546E7A));
                g2.setStroke(new BasicStroke(1.8f));
                if (a.equals(b)) {
                    g2.draw(new Ellipse2D.Double(a.getX() - 14, a.getY() - 58, 28, 28));
                    arrow(g2, new Point2D.Double(a.getX() + 9, a.getY() - 32), Math.PI / 2 + 0.6);
                } else {
                    double ang = Math.atan2(b.getY() - a.getY(), b.getX() - a.getX());
                    Point2D s = new Point2D.Double(a.getX() + 30 * Math.cos(ang), a.getY() + 30 * Math.sin(ang));
                    Point2D d = new Point2D.Double(b.getX() - 32 * Math.cos(ang), b.getY() - 32 * Math.sin(ang));
                    g2.draw(new Line2D.Double(s, d));
                    arrow(g2, d, ang);
                }
            }
        }
        FontMetrics fm = g2.getFontMetrics();
        for (String name : g.nodes) {
            Point2D c = p.get(name);
            boolean rec = g.recursive.contains(name);
            g2.setColor(rec ? new Color(0xFFCCBC) : new Color(0xBBDEFB));
            g2.fill(new Ellipse2D.Double(c.getX() - 30, c.getY() - 30, 60, 60));
            g2.setColor(rec ? new Color(0xD84315) : new Color(0x1565C0));
            g2.setStroke(new BasicStroke(2f));
            g2.draw(new Ellipse2D.Double(c.getX() - 30, c.getY() - 30, 60, 60));
            g2.setColor(Color.BLACK);
            String label = name.substring(name.indexOf('.') + 1);
            g2.drawString(label, (float) (c.getX() - fm.stringWidth(label) / 2.0), (float) (c.getY() + 4));
            g2.setFont(getFont().deriveFont(10f));
            String cls = name.substring(0, name.indexOf('.'));
            g2.setColor(Color.DARK_GRAY);
            g2.drawString(cls, (float) (c.getX() - g2.getFontMetrics().stringWidth(cls) / 2.0), (float) (c.getY() + 46));
            g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
        }
    }

    private void arrow(Graphics2D g, Point2D tip, double ang) {
        Path2D p = new Path2D.Double();
        p.moveTo(tip.getX(), tip.getY());
        p.lineTo(tip.getX() - 10 * Math.cos(ang - 0.4), tip.getY() - 10 * Math.sin(ang - 0.4));
        p.lineTo(tip.getX() - 10 * Math.cos(ang + 0.4), tip.getY() - 10 * Math.sin(ang + 0.4));
        p.closePath();
        g.fill(p);
    }
}
