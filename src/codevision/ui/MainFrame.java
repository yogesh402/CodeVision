package codevision.ui;

import codevision.Analysis;
import codevision.ReportWriter;
import codevision.analysis.*;
import codevision.model.AstNode;
import codevision.runtime.*;
import javax.swing.*;
import javax.swing.table.*;
import javax.swing.text.*;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/** The CodeVision main window: code editor on the left, analysis tabs on the right. */
public final class MainFrame extends JFrame {
    private static final Color CUR_LINE = new Color(0xFFE0B2), PICK_LINE = new Color(0xBBDEFB);

    private final JTextArea editor = new JTextArea(Samples.ALL.values().iterator().next());
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel status = new JLabel(" Ready. Press Analyze (F5), then Run & Trace (F6).");
    private final JButton runBtn = new JButton("Run & Trace  (F6)");
    private Analysis current;
    private Object lineHighlight;

    // tabs
    private final JEditorPane overview = new JEditorPane("text/html", "");
    private final JTree astTree = new JTree(new DefaultMutableTreeNode("Analyze a program"));
    private final JLabel astInfo = new JLabel(" ");
    private final DefaultTableModel explainModel = new DefaultTableModel(new String[]{"Line", "Code", "What happens"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable explainTable = new JTable(explainModel);
    private final JComboBox<String> methodBox = new JComboBox<>();
    private final CfgPanel cfgPanel = new CfgPanel();
    private final GraphPanel graphPanel = new GraphPanel();
    private final JTextArea graphText = mono(new JTextArea());
    private final JTree callTree = new JTree(new DefaultMutableTreeNode("Run & Trace to see the call tree"));
    private final JLabel callInfo = new JLabel(" ");
    private final DefaultTableModel memModel = new DefaultTableModel(new String[]{"Line", "Region", "What", "Bytes", "Note"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextArea memText = mono(new JTextArea());
    private final StackHeapPanel stackHeap = new StackHeapPanel();
    private final JSlider slider = new JSlider(0, 0, 0);
    private final JLabel stepLabel = new JLabel("No trace yet");
    private final JTextArea changes = mono(new JTextArea(4, 40));
    private final javax.swing.Timer playTimer;
    private final DefaultTableModel cxModel = new DefaultTableModel(new String[]{"Method", "Time", "Space", "Why"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextArea cxText = mono(new JTextArea());
    private final JTextArea outText = mono(new JTextArea());

    private static JTextArea mono(JTextArea a) {
        a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        a.setEditable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        return a;
    }

    public static void launch() {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel("javax.swing.plaf.nimbus.NimbusLookAndFeel"); } catch (Exception ignored) { }
            MainFrame f = new MainFrame();
            f.setVisible(true);
            f.analyze();
        });
    }

    private MainFrame() {
        super("CodeVision - Code Explanation & Visualization");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1500, 900);
        setLocationRelativeTo(null);

        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 15));
        editor.setTabSize(4);
        editor.setMargin(new Insets(4, 6, 4, 6));
        JScrollPane editorScroll = new JScrollPane(editor);
        editorScroll.setRowHeaderView(new LineNumbers(editor));

        tabs.addTab("Overview", new JScrollPane(overview));
        overview.setEditable(false);
        tabs.addTab("AST Tree", astTab());
        tabs.addTab("Explanation", explainTab());
        tabs.addTab("Flowchart", flowTab());
        tabs.addTab("Call Graph", graphTab());
        tabs.addTab("Call Tree", callTab());
        tabs.addTab("Memory", memoryTab());
        tabs.addTab("Execution Trace", traceTab());
        tabs.addTab("Complexity", complexityTab());
        tabs.addTab("Output", new JScrollPane(outText));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorScroll, tabs);
        split.setResizeWeight(0.34);
        split.setDividerLocation(500);

        setLayout(new BorderLayout());
        add(toolbar(), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        add(status, BorderLayout.SOUTH);
        setJMenuBar(menu());

        playTimer = new javax.swing.Timer(450, e -> {
            if (slider.getValue() < slider.getMaximum()) slider.setValue(slider.getValue() + 1);
            else ((javax.swing.Timer) e.getSource()).stop();
        });
        bindKey("F5", this::analyze);
        bindKey("F6", this::runTrace);
    }

    private void bindKey(String key, Runnable r) {
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        getRootPane().getActionMap().put(key, new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    // ------------------------------------------------------------------ chrome
    private JToolBar toolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        JButton open = new JButton("Open...");
        open.addActionListener(e -> openFile());
        JComboBox<String> samples = new JComboBox<>(Samples.ALL.keySet().toArray(new String[0]));
        samples.addActionListener(e -> { editor.setText(Samples.ALL.get((String) samples.getSelectedItem())); editor.setCaretPosition(0); analyze(); });
        JButton an = new JButton("Analyze  (F5)");
        an.addActionListener(e -> analyze());
        runBtn.addActionListener(e -> runTrace());
        tb.add(open); tb.addSeparator();
        tb.add(new JLabel(" Examples: ")); tb.add(samples); tb.addSeparator();
        tb.add(an); tb.add(runBtn);
        return tb;
    }

    private JMenuBar menu() {
        JMenuBar mb = new JMenuBar();
        JMenu f = new JMenu("File");
        JMenuItem o = new JMenuItem("Open Java file..."), x = new JMenuItem("Export report (Markdown)..."), q = new JMenuItem("Exit");
        o.addActionListener(e -> openFile());
        x.addActionListener(e -> exportReport());
        q.addActionListener(e -> System.exit(0));
        f.add(o); f.add(x); f.addSeparator(); f.add(q);
        mb.add(f);
        return mb;
    }

    private void openFile() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try { editor.setText(Files.readString(fc.getSelectedFile().toPath())); editor.setCaretPosition(0); analyze(); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Could not read file: " + ex.getMessage()); }
        }
    }

    private void exportReport() {
        if (current == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("codevision-report.md"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try { Files.writeString(fc.getSelectedFile().toPath(), ReportWriter.markdown(current)); setStatus("Report saved to " + fc.getSelectedFile()); }
            catch (Exception ex) { JOptionPane.showMessageDialog(this, "Could not save: " + ex.getMessage()); }
        }
    }

    private void setStatus(String s) { status.setText(" " + s); }

    // ------------------------------------------------------------------ editor highlighting
    private void highlight(int line, Color c) {
        Highlighter h = editor.getHighlighter();
        if (lineHighlight != null) { h.removeHighlight(lineHighlight); lineHighlight = null; }
        if (line < 1 || line > editor.getLineCount()) return;
        try {
            int s = editor.getLineStartOffset(line - 1), e = editor.getLineEndOffset(line - 1);
            lineHighlight = h.addHighlight(s, e, new DefaultHighlighter.DefaultHighlightPainter(c));
            editor.scrollRectToVisible(editor.modelToView2D(s).getBounds());
        } catch (BadLocationException ignored) { }
    }

    // ------------------------------------------------------------------ static analysis
    private void analyze() {
        current = Analysis.analyze(editor.getText());
        Analysis a = current;
        stopPlay();
        slider.setMaximum(0); slider.setValue(0);
        stepLabel.setText("No trace yet");
        stackHeap.setStep(null, null);
        cfgPanel.setLineCounts(null); cfgPanel.setCurrentLine(-1);
        changes.setText("");
        callTree.setModel(new DefaultTreeModel(new DefaultMutableTreeNode("Run & Trace to see the call tree")));
        callInfo.setText(" ");
        outText.setText("Press Run & Trace (F6) to execute the program and see its output and measured resource use.");
        highlight(-1, CUR_LINE);
        runBtn.setEnabled(a.ok());
        refreshOverview(a);
        if (!a.ok()) {
            tabs.setSelectedIndex(0);
            setStatus("Syntax error - fix the code and analyze again.");
            for (String e : a.errors) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^line (\\d+)").matcher(e);
                if (m.find()) { highlight(Integer.parseInt(m.group(1)), new Color(0xFFCDD2)); break; }
            }
            return;
        }
        refreshAst(a); refreshExplain(a); refreshFlow(a); refreshGraph(a); refreshMemory(a); refreshComplexity(a);
        Aive.Recommendation top = a.aive.get(0);
        int idx = tabs.indexOfTab(top.tab());
        if (idx >= 0 && !top.tab().equals("Call Tree") && !top.tab().equals("Execution Trace")) tabs.setSelectedIndex(idx);
        else tabs.setSelectedIndex(0);
        setStatus("Analyzed. AIVE suggests: " + top.view() + ". Press Run & Trace (F6) for the live execution views.");
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private void refreshOverview(Analysis a) {
        StringBuilder h = new StringBuilder("<html><body style='font-family:sans-serif;font-size:13pt;margin:14px'>");
        h.append("<h1 style='color:#1565C0'>CodeVision</h1>");
        if (!a.ok()) {
            h.append("<h2 style='color:#C62828'>Syntax errors</h2><ul>");
            for (String e : a.errors) h.append("<li>").append(esc(e)).append("</li>");
            h.append("</ul></body></html>");
            overview.setText(h.toString());
            return;
        }
        ProgramInfo i = a.info;
        h.append("<h2>Program summary</h2><table cellpadding='4'>");
        row(h, "Source size", i.sourceBytes + " bytes in " + i.sourceLines.length + " lines");
        row(h, "Classes / methods", i.classes.size() + " / " + i.methods.size());
        row(h, "Loops / decisions", i.loops + " / " + i.branches);
        row(h, "Object / array creation sites", i.objectsCreated + " / " + i.arraysCreated);
        row(h, "Syntax tree", a.ast.size() + " nodes, height " + a.ast.height());
        row(h, "Recursive methods", a.callGraph.recursive.isEmpty() ? "none" : esc(a.callGraph.recursive.toString()));
        row(h, "Estimated time / space", a.complexity.overallTime + " / " + a.complexity.overallSpace);
        row(h, "Static memory (once per site)", "stack frames " + a.memory.stackBytes + " B, heap " + a.memory.heapBytes + " B");
        h.append("</table><h2>AIVE: which views explain this program best</h2><p>The Adaptive Intelligent Visualization Engine inspected the code structure and ranked these views:</p><ol>");
        for (Aive.Recommendation r : a.aive)
            h.append("<li><b>").append(esc(r.view())).append("</b> <font color='#607D8B'>(score ").append(r.score()).append(", tab: ").append(esc(r.tab())).append(")</font><br>")
             .append(esc(r.reason())).append("</li>");
        h.append("</ol><p><i>Next step:</i> press <b>Run &amp; Trace (F6)</b> to execute the code and watch the stack, heap, call tree and real memory use.</p></body></html>");
        overview.setText(h.toString());
        overview.setCaretPosition(0);
    }

    private static void row(StringBuilder h, String k, String v) {
        h.append("<tr><td><b>").append(k).append("</b></td><td>").append(v).append("</td></tr>");
    }

    // ---- AST
    private JPanel astTab() {
        JPanel p = new JPanel(new BorderLayout());
        astInfo.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        p.add(astInfo, BorderLayout.NORTH);
        p.add(new JScrollPane(astTree), BorderLayout.CENTER);
        astTree.addTreeSelectionListener(e -> {
            Object o = e.getPath() == null ? null : ((DefaultMutableTreeNode) e.getPath().getLastPathComponent()).getUserObject();
            if (o instanceof AstNode n && n.line > 0) highlight(n.line, PICK_LINE);
        });
        return p;
    }

    private void refreshAst(Analysis a) {
        astTree.setModel(new DefaultTreeModel(toTree(a.ast)));
        for (int r = 0; r < Math.min(astTree.getRowCount(), 400); r++) astTree.expandRow(r);
        astInfo.setText("Abstract Syntax Tree: " + a.ast.size() + " nodes, height " + a.ast.height() + ". Click a node to highlight its source line.");
    }

    private static DefaultMutableTreeNode toTree(AstNode n) {
        DefaultMutableTreeNode t = new DefaultMutableTreeNode(n);
        for (AstNode c : n.children) t.add(toTree(c));
        return t;
    }

    // ---- Explanation
    private static final class WrapRenderer extends JTextArea implements TableCellRenderer {
        WrapRenderer() { setLineWrap(true); setWrapStyleWord(true); setOpaque(true); setBorder(BorderFactory.createEmptyBorder(3, 5, 3, 5)); }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            setText(v == null ? "" : v.toString());
            setFont(c == 1 ? new Font(Font.MONOSPACED, Font.PLAIN, 12) : t.getFont());
            setBackground(sel ? t.getSelectionBackground() : t.getBackground());
            setForeground(sel ? t.getSelectionForeground() : t.getForeground());
            setSize(t.getColumnModel().getColumn(c).getWidth(), Short.MAX_VALUE);
            return this;
        }
    }

    private JScrollPane explainTab() {
        explainTable.setDefaultRenderer(Object.class, new WrapRenderer());
        explainTable.getColumnModel().getColumn(0).setMaxWidth(60);
        explainTable.getColumnModel().getColumn(1).setPreferredWidth(240);
        explainTable.getColumnModel().getColumn(2).setPreferredWidth(520);
        explainTable.getSelectionModel().addListSelectionListener(e -> {
            int r = explainTable.getSelectedRow();
            if (!e.getValueIsAdjusting() && r >= 0) highlight(Integer.parseInt(explainModel.getValueAt(r, 0).toString()), PICK_LINE);
        });
        explainTable.addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { fitRows(explainTable); } });
        return new JScrollPane(explainTable);
    }

    private static void fitRows(JTable t) {
        for (int r = 0; r < t.getRowCount(); r++) {
            int h = 22;
            for (int c = 0; c < t.getColumnCount(); c++) {
                Component comp = t.prepareRenderer(t.getCellRenderer(r, c), r, c);
                h = Math.max(h, comp.getPreferredSize().height);
            }
            t.setRowHeight(r, h);
        }
    }

    private void refreshExplain(Analysis a) {
        explainModel.setRowCount(0);
        for (LineExplainer.Row r : a.explanation) explainModel.addRow(new Object[]{r.line(), r.code(), r.text()});
        SwingUtilities.invokeLater(() -> fitRows(explainTable));
    }

    // ---- Flowchart
    private JPanel flowTab() {
        JPanel p = new JPanel(new BorderLayout());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT));
        top.add(new JLabel("Method:")); top.add(methodBox);
        top.add(new JLabel("   Diamond = decision, red arrow = loop back-edge. After Run & Trace the boxes are colored by how often each line ran (x N)."));
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(cfgPanel), BorderLayout.CENTER);
        methodBox.addActionListener(e -> {
            if (current != null && methodBox.getSelectedItem() != null) cfgPanel.setCfg(current.cfgs.get((String) methodBox.getSelectedItem()));
        });
        cfgPanel.onNodeClick(l -> highlight(l, PICK_LINE));
        return p;
    }

    private void refreshFlow(Analysis a) {
        methodBox.removeAllItems();
        for (String k : a.cfgs.keySet()) methodBox.addItem(k);
        if (methodBox.getItemCount() > 0) {
            int pick = 0, i = 0;
            for (String k : a.cfgs.keySet()) { if (k.contains("main(")) pick = i; i++; }
            for (i = 0; i < methodBox.getItemCount(); i++) {
                String k = methodBox.getItemAt(i);
                if (!k.contains("main(") && (a.info.methods.stream().anyMatch(m -> (m.cls + "." + m.display()).equals(k) && m.branches + m.loops > 0))) { pick = i; break; }
            }
            methodBox.setSelectedIndex(pick);
        }
    }

    // ---- Call graph
    private JSplitPane graphTab() {
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, graphPanel, new JScrollPane(graphText));
        sp.setResizeWeight(0.7);
        return sp;
    }

    private void refreshGraph(Analysis a) {
        graphPanel.setGraph(a.callGraph);
        StringBuilder sb = new StringBuilder("Edges (caller -> callees):\n");
        for (Map.Entry<String, Set<String>> e : a.callGraph.edges.entrySet())
            sb.append("  ").append(e.getKey()).append(" -> ").append(e.getValue().isEmpty() ? "-" : e.getValue()).append('\n');
        sb.append("\nStrongly connected components (Tarjan): ").append(a.callGraph.sccs).append('\n');
        sb.append("Recursive methods (SCC with a cycle): ").append(a.callGraph.recursive.isEmpty() ? "none" : a.callGraph.recursive).append('\n');
        sb.append("Topological order, callers first: ").append(a.callGraph.topoOrder).append('\n');
        graphText.setText(sb.toString());
        graphText.setCaretPosition(0);
    }

    // ---- Call tree
    private JPanel callTab() {
        JPanel p = new JPanel(new BorderLayout());
        callInfo.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        p.add(callInfo, BorderLayout.NORTH);
        p.add(new JScrollPane(callTree), BorderLayout.CENTER);
        callTree.addTreeSelectionListener(e -> {
            Object o = e.getPath() == null ? null : ((DefaultMutableTreeNode) e.getPath().getLastPathComponent()).getUserObject();
            if (o instanceof CallTree.Node n && current != null && current.trace != null) { slider.setValue(Math.min(n.firstStep, slider.getMaximum())); }
        });
        return p;
    }

    private static DefaultMutableTreeNode toTree(CallTree.Node n) {
        DefaultMutableTreeNode t = new DefaultMutableTreeNode(n) { @Override public String toString() { return n.label; } };
        for (CallTree.Node c : n.children) t.add(toTree(c));
        return t;
    }

    private void refreshCallTree(Analysis a) {
        CallTree ct = a.callTree;
        if (ct == null || ct.root == null) { callInfo.setText("No calls recorded."); return; }
        callTree.setModel(new DefaultTreeModel(toTree(ct.root)));
        for (int r = 0; r < Math.min(callTree.getRowCount(), 500); r++) callTree.expandRow(r);
        String rep = ct.repeats.isEmpty() ? "no repeated calls" : "repeated identical calls: " + ct.repeats + "  (candidates for memoization / dynamic programming)";
        callInfo.setText("<html>" + ct.calls + " method calls, tree depth " + ct.maxDepth + ", " + esc(rep) + ". Click a call to jump to it in the Execution Trace.</html>");
    }

    // ---- Memory
    private JSplitPane memoryTab() {
        JTable t = new JTable(memModel);
        t.getColumnModel().getColumn(0).setMaxWidth(55);
        t.getColumnModel().getColumn(1).setMaxWidth(70);
        t.getColumnModel().getColumn(2).setPreferredWidth(260);
        t.getColumnModel().getColumn(3).setMaxWidth(80);
        t.getColumnModel().getColumn(4).setPreferredWidth(360);
        t.getSelectionModel().addListSelectionListener(e -> {
            int r = t.getSelectedRow();
            if (!e.getValueIsAdjusting() && r >= 0) highlight(Integer.parseInt(memModel.getValueAt(r, 0).toString()), PICK_LINE);
        });
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(memText));
        sp.setResizeWeight(0.6);
        return sp;
    }

    private void refreshMemory(Analysis a) {
        memModel.setRowCount(0);
        for (MemoryEstimator.Item m : a.memory.items) memModel.addRow(new Object[]{m.line(), m.region(), m.what(), m.bytes() + (m.exact() ? "" : "+"), m.note()});
        memText.setText(memorySummary(a));
        memText.setCaretPosition(0);
    }

    private String memorySummary(Analysis a) {
        StringBuilder sb = new StringBuilder();
        sb.append("HOW MUCH MEMORY DOES THIS CODE USE?\n\n");
        sb.append("Source file ........... ").append(a.info.sourceBytes).append(" bytes\n");
        if (a.compiled != null && a.compiled.bytecodeBytes > 0) sb.append("Compiled bytecode ..... ").append(a.compiled.bytecodeBytes).append(" bytes (.class files)\n");
        sb.append("\nSTATIC ESTIMATE (from the code, per site, before running)\n");
        sb.append("  stack, all frames once ... ").append(a.memory.stackBytes).append(" bytes\n");
        sb.append("  heap, allocation sites ... ").append(a.memory.heapBytes).append(" bytes ('+' rows depend on input size)\n");
        if (a.stats != null && a.stats.measured) {
            sb.append("\nMEASURED WHILE RUNNING (real JVM, 64 MB heap limit)\n");
            sb.append("  bytes allocated by main thread ... ").append(a.stats.allocatedBytes).append("\n");
            sb.append("  peak heap in use ................. ").append(a.stats.peakHeapBytes).append(" bytes (whole JVM, includes runtime classes)\n");
            sb.append("  CPU time ......................... ").append(String.format("%.3f ms", a.stats.cpuNs / 1e6)).append("\n");
            if (a.trace != null) sb.append("  deepest call stack ............... ").append(a.trace.maxDepth).append(" frames\n");
            sb.append("\nNote: measured allocation also contains JVM start-up work (e.g. string concatenation and class loading), so tiny programs\n")
              .append("show a few hundred KB even when their own objects are small.\n");
        } else sb.append("\nRun & Trace to add measured values (bytes really allocated, peak heap, CPU time).\n");
        for (String n : a.memory.notes) sb.append("\n* ").append(n);
        return sb.toString();
    }

    // ---- Execution trace
    private JPanel traceTab() {
        JPanel p = new JPanel(new BorderLayout());
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JButton prev = new JButton("< Prev"), next = new JButton("Next >"), play = new JButton("Play");
        prev.addActionListener(e -> slider.setValue(slider.getValue() - 1));
        next.addActionListener(e -> slider.setValue(slider.getValue() + 1));
        play.addActionListener(e -> { if (playTimer.isRunning()) { playTimer.stop(); play.setText("Play"); } else { if (slider.getValue() >= slider.getMaximum()) slider.setValue(0); playTimer.start(); play.setText("Pause"); } });
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        left.add(prev); left.add(play); left.add(next);
        bar.add(left, BorderLayout.WEST);
        bar.add(slider, BorderLayout.CENTER);
        JPanel north = new JPanel(new BorderLayout());
        north.add(bar, BorderLayout.NORTH);
        stepLabel.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 8));
        north.add(stepLabel, BorderLayout.SOUTH);
        p.add(north, BorderLayout.NORTH);
        p.add(new JScrollPane(stackHeap), BorderLayout.CENTER);
        JScrollPane cs = new JScrollPane(changes);
        cs.setBorder(BorderFactory.createTitledBorder("What changed in this step"));
        p.add(cs, BorderLayout.SOUTH);
        slider.addChangeListener(e -> showStep(slider.getValue()));
        return p;
    }

    private void stopPlay() { if (playTimer != null) playTimer.stop(); }

    private void showStep(int i) {
        if (current == null || current.trace == null || current.trace.steps.isEmpty()) return;
        List<Trace.Step> steps = current.trace.steps;
        i = Math.max(0, Math.min(i, steps.size() - 1));
        Trace.Step s = steps.get(i), prev = i > 0 ? steps.get(i - 1) : null;
        stackHeap.setStep(s, prev);
        cfgPanel.setCurrentLine(s.line);
        highlight(s.line, CUR_LINE);
        stepLabel.setText("Step " + (i + 1) + " of " + steps.size() + (current.trace.truncated && i == steps.size() - 1 ? " (trace limit reached)" : "")
                + "  -  about to execute line " + s.line + " in " + s.method + "()   -   stack depth " + s.frames.size());
        changes.setText(diff(prev, s));
        changes.setCaretPosition(0);
    }

    private static String diff(Trace.Step prev, Trace.Step cur) {
        StringBuilder sb = new StringBuilder();
        if (prev == null) { sb.append("Program starts: the JVM calls main().\n"); }
        else {
            if (cur.frames.size() > prev.frames.size()) {
                Trace.Frame f = cur.frames.get(cur.frames.size() - 1);
                sb.append("CALL: new stack frame pushed for ").append(f.method).append("(").append(f.args).append(")\n");
            } else if (cur.frames.size() < prev.frames.size()) sb.append("RETURN: a stack frame was popped.\n");
        }
        Map<String, String> before = new HashMap<>();
        if (prev != null) {
            for (int i = 0; i < prev.frames.size(); i++) for (Trace.Var v : prev.frames.get(i).vars) before.put(i + ":" + prev.frames.get(i).method + ":" + v.name, v.value);
            for (Trace.Obj o : prev.heap.values()) for (Trace.Var v : o.fields) before.put("o" + o.id + ":" + v.name, v.value);
            for (Trace.Obj o : cur.heap.values()) if (!prev.heap.containsKey(o.id)) sb.append("NEW OBJECT on heap: ").append(o.type).append(" @").append(o.id).append('\n');
        }
        for (int i = 0; i < cur.frames.size(); i++)
            for (Trace.Var v : cur.frames.get(i).vars) {
                String old = before.get(i + ":" + cur.frames.get(i).method + ":" + v.name);
                if (old != null && !old.equals(v.value)) sb.append(cur.frames.get(i).method).append(".").append(v.name).append(": ").append(old).append(" -> ").append(v.value).append('\n');
                else if (old == null && prev != null && cur.frames.size() <= prev.frames.size()) sb.append("new variable ").append(cur.frames.get(i).method).append(".").append(v.name).append(" = ").append(v.value).append('\n');
            }
        for (Trace.Obj o : cur.heap.values())
            for (Trace.Var v : o.fields) {
                String old = before.get("o" + o.id + ":" + v.name);
                if (old != null && !old.equals(v.value)) sb.append(o.type).append(" @").append(o.id).append(" ").append(v.name).append(": ").append(old).append(" -> ").append(v.value).append('\n');
            }
        if (sb.length() == 0) sb.append("(no variable changed before this line)\n");
        sb.append("\nThe highlighted line has NOT executed yet; the diagram shows the state just before it runs.");
        return sb.toString();
    }

    // ---- Complexity
    private JSplitPane complexityTab() {
        JTable t = new JTable(cxModel);
        t.setDefaultRenderer(Object.class, new WrapRenderer());
        t.getColumnModel().getColumn(0).setPreferredWidth(200);
        t.getColumnModel().getColumn(1).setMaxWidth(110);
        t.getColumnModel().getColumn(2).setMaxWidth(110);
        t.getColumnModel().getColumn(3).setPreferredWidth(520);
        t.addComponentListener(new ComponentAdapter() { @Override public void componentResized(ComponentEvent e) { fitRows(t); } });
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(t), new JScrollPane(cxText));
        sp.setResizeWeight(0.6);
        return sp;
    }

    private void refreshComplexity(Analysis a) {
        cxModel.setRowCount(0);
        for (ComplexityEstimator.MethodComplexity c : a.complexity.methods) cxModel.addRow(new Object[]{c.method(), c.time(), c.space(), c.reason()});
        StringBuilder sb = new StringBuilder("Whole program: time " + a.complexity.overallTime + ", space " + a.complexity.overallSpace + "\n");
        for (String n : a.complexity.notes) sb.append("\n* ").append(n);
        cxText.setText(sb.toString());
    }

    // ------------------------------------------------------------------ dynamic run
    private void runTrace() {
        if (current == null || !current.ok()) return;
        if (!current.source.equals(editor.getText())) analyze();
        if (current == null || !current.ok()) return;
        final Analysis a = current;
        runBtn.setEnabled(false);
        setStatus("Compiling, tracing and profiling the program in a separate JVM...");
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() { a.runDynamic(2000, 15_000); return null; }
            @Override protected void done() {
                runBtn.setEnabled(true);
                if (a != current) return;
                if (!a.runErrors.isEmpty()) {
                    outText.setText("The program could not be run:\n\n" + String.join("\n", a.runErrors));
                    tabs.setSelectedIndex(tabs.indexOfTab("Output"));
                    setStatus("Run failed - see Output tab.");
                    return;
                }
                refreshCallTree(a);
                refreshMemory(a);
                refreshOutput(a);
                Map<Integer, Integer> counts = new HashMap<>();
                List<Trace.Step> ts = a.trace.steps;
                for (int i = 0; i < ts.size(); i++) {
                    Trace.Step s = ts.get(i);
                    if (i > 0) {
                        Trace.Step p = ts.get(i - 1);
                        int d = s.frames.size();
                        // returning into the caller's pending line is a continuation of that line, not a new execution
                        if (d < p.frames.size() && d > 0 && p.frames.get(d - 1).line == s.line) continue;
                    }
                    counts.merge(s.line, 1, Integer::sum);
                }
                cfgPanel.setLineCounts(counts);
                slider.setMaximum(Math.max(0, a.trace.steps.size() - 1));
                slider.setValue(0);
                showStep(0);
                Aive.Recommendation top = a.aive.get(0);
                tabs.setSelectedIndex(tabs.indexOfTab(top.tab().equals("Call Tree") ? "Call Tree" : "Execution Trace"));
                setStatus("Traced " + a.trace.steps.size() + " executed lines" + (a.trace.truncated ? " (limit reached)" : "") + ". Drag the slider to time-travel.");
            }
        }.execute();
    }

    private void refreshOutput(Analysis a) {
        StringBuilder sb = new StringBuilder();
        sb.append("PROGRAM OUTPUT\n--------------\n").append(a.stats != null && a.stats.measured ? a.stats.stdout : a.trace.output).append("\n");
        if (a.stats != null && !a.stats.stderr.isBlank()) sb.append("\nERRORS (stderr)\n---------------\n").append(a.stats.stderr).append("\n");
        if (!a.trace.error.isBlank()) sb.append("\nTRACER NOTES\n------------\n").append(a.trace.error).append("\n");
        sb.append("\nEXECUTION FACTS\n---------------\n");
        sb.append("Lines executed (trace steps): ").append(a.trace.steps.size()).append(a.trace.truncated ? " (trace truncated)" : "").append("\n");
        sb.append("Deepest call stack: ").append(a.trace.maxDepth).append(" frames\n");
        if (a.stats != null && a.stats.measured) {
            sb.append("Bytes allocated: ").append(a.stats.allocatedBytes).append("\n");
            sb.append("Peak heap in use: ").append(a.stats.peakHeapBytes).append(" bytes\n");
            sb.append(String.format("CPU time: %.3f ms%n", a.stats.cpuNs / 1e6));
            sb.append(String.format("Wall time: %.3f ms%n", a.stats.wallNs / 1e6));
        }
        if (a.stats != null && a.stats.timedOut) sb.append("The program was stopped because it ran too long.\n");
        outText.setText(sb.toString());
        outText.setCaretPosition(0);
    }
}
