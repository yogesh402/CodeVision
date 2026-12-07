package codevision.ui;

import javax.swing.*;
import javax.swing.event.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;

/** Line-number gutter for a JTextArea. */
final class LineNumbers extends JComponent {
    private final JTextArea ta;

    LineNumbers(JTextArea ta) {
        this.ta = ta;
        setFont(ta.getFont());
        setOpaque(true);
        setBackground(new Color(0xF3F4F6));
        ta.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { update(); }
            public void removeUpdate(DocumentEvent e) { update(); }
            public void changedUpdate(DocumentEvent e) { update(); }
        });
    }

    private void update() { revalidate(); repaint(); }

    @Override public Dimension getPreferredSize() {
        int digits = Math.max(2, String.valueOf(ta.getLineCount()).length());
        return new Dimension(getFontMetrics(getFont()).charWidth('0') * digits + 16, ta.getHeight());
    }

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setFont(getFont());
        g.setColor(new Color(0x8A8F98));
        FontMetrics fm = g.getFontMetrics();
        Rectangle clip = g.getClipBounds();
        try {
            int first = ta.getLineOfOffset(ta.viewToModel2D(new Point(0, clip.y)));
            int last = ta.getLineOfOffset(ta.viewToModel2D(new Point(0, clip.y + clip.height)));
            for (int line = first; line <= last; line++) {
                Rectangle2D r = ta.modelToView2D(ta.getLineStartOffset(line));
                String n = String.valueOf(line + 1);
                g.drawString(n, getWidth() - 8 - fm.stringWidth(n), (int) (r.getY() + r.getHeight() - fm.getDescent()));
            }
        } catch (Exception ignored) { }
    }
}
