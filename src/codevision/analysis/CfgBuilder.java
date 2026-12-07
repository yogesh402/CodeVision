package codevision.analysis;

import com.sun.source.tree.*;
import java.util.*;

/** Builds a {@link Cfg} from a method's statements (structured control flow). */
public final class CfgBuilder {
    private record Exit(Cfg.Node node, String label) {}
    private static final class Ctx {
        final boolean isLoop; final Cfg.Node cont; final List<Exit> breaks = new ArrayList<>();
        Ctx(boolean isLoop, Cfg.Node cont) { this.isLoop = isLoop; this.cont = cont; }
    }

    private final ProgramInfo info;
    private Cfg g;
    private final Deque<Ctx> ctx = new ArrayDeque<>();

    private CfgBuilder(ProgramInfo info) { this.info = info; }

    public static Cfg build(ProgramInfo.MethodInfo m, ProgramInfo info) {
        return new CfgBuilder(info).run(m);
    }

    private Cfg run(ProgramInfo.MethodInfo m) {
        g = new Cfg(m.display());
        g.start = g.node(Cfg.Type.START, "Start " + m.display(), m.line);
        g.end = g.node(Cfg.Type.END, "End", m.line);
        List<Exit> exits = List.of(new Exit(g.start, ""));
        if (m.tree.getBody() != null) exits = seq(m.tree.getBody().getStatements(), exits);
        connect(exits, g.end);
        g.finish();
        return g;
    }

    private void connect(List<Exit> in, Cfg.Node to) {
        for (Exit e : in) g.edge(e.node(), to, e.label());
    }

    private List<Exit> seq(List<? extends StatementTree> stmts, List<Exit> in) {
        for (StatementTree s : stmts) in = stmt(s, in);
        return in;
    }

    private static List<Exit> join(List<Exit> a, List<Exit> b) {
        List<Exit> r = new ArrayList<>(a);
        r.addAll(b);
        return r;
    }

    private String text(Tree t) { return Texts.oneLine(t, 34); }

    private List<Exit> stmt(StatementTree s, List<Exit> in) {
        int line = info.lineOf(s);
        switch (s.getKind()) {
            case BLOCK:
                return seq(((BlockTree) s).getStatements(), in);
            case IF: {
                IfTree t = (IfTree) s;
                Cfg.Node d = g.node(Cfg.Type.DECISION, text(t.getCondition()) + " ?", line);
                connect(in, d);
                List<Exit> a = stmt(t.getThenStatement(), List.of(new Exit(d, "true")));
                List<Exit> b = t.getElseStatement() != null
                        ? stmt(t.getElseStatement(), List.of(new Exit(d, "false")))
                        : List.of(new Exit(d, "false"));
                return join(a, b);
            }
            case WHILE_LOOP: {
                WhileLoopTree t = (WhileLoopTree) s;
                Cfg.Node d = g.node(Cfg.Type.DECISION, "while " + text(t.getCondition()), line);
                connect(in, d);
                return loopBody(d, d, t.getStatement());
            }
            case DO_WHILE_LOOP: {
                DoWhileLoopTree t = (DoWhileLoopTree) s;
                Cfg.Node d = g.node(Cfg.Type.DECISION, "while " + text(t.getCondition()), line);
                Ctx c = new Ctx(true, d);
                ctx.push(c);
                int first = g.nodes.size();
                List<Exit> body = stmt(t.getStatement(), in);
                ctx.pop();
                connect(body, d);
                if (g.nodes.size() > first) g.edge(d, g.nodes.get(first), "true");
                return join(List.of(new Exit(d, "false")), c.breaks);
            }
            case FOR_LOOP: {
                ForLoopTree t = (ForLoopTree) s;
                List<Exit> cur = in;
                for (StatementTree init : t.getInitializer()) cur = stmt(init, cur);
                Cfg.Node d = g.node(Cfg.Type.DECISION, t.getCondition() == null ? "for (;;)" : text(t.getCondition()) + " ?", line);
                connect(cur, d);
                Cfg.Node upd = null;
                if (!t.getUpdate().isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (ExpressionStatementTree u : t.getUpdate()) sb.append(sb.length() > 0 ? ", " : "").append(text(u));
                    upd = g.node(Cfg.Type.STMT, sb.toString(), line);
                    g.edge(upd, d, "");
                }
                return loopBody(d, upd != null ? upd : d, t.getStatement(), upd);
            }
            case ENHANCED_FOR_LOOP: {
                EnhancedForLoopTree t = (EnhancedForLoopTree) s;
                Cfg.Node d = g.node(Cfg.Type.DECISION, "for each " + t.getVariable().getName() + " in " + text(t.getExpression()), line);
                connect(in, d);
                return loopBody(d, d, t.getStatement());
            }
            case RETURN: {
                Cfg.Node n = g.node(Cfg.Type.STMT, text(s), line);
                connect(in, n);
                g.edge(n, g.end, "return");
                return List.of();
            }
            case THROW: {
                Cfg.Node n = g.node(Cfg.Type.STMT, text(s), line);
                connect(in, n);
                g.edge(n, g.end, "throw");
                return List.of();
            }
            case BREAK: {
                Cfg.Node n = g.node(Cfg.Type.STMT, "break", line);
                connect(in, n);
                if (!ctx.isEmpty()) ctx.peek().breaks.add(new Exit(n, ""));
                return List.of();
            }
            case CONTINUE: {
                Cfg.Node n = g.node(Cfg.Type.STMT, "continue", line);
                connect(in, n);
                for (Ctx c : ctx) if (c.isLoop) { g.edge(n, c.cont, ""); break; }
                return List.of();
            }
            case SWITCH: {
                SwitchTree t = (SwitchTree) s;
                Cfg.Node d = g.node(Cfg.Type.DECISION, "switch " + text(t.getExpression()), line);
                connect(in, d);
                Ctx c = new Ctx(false, null);
                ctx.push(c);
                List<Exit> fall = new ArrayList<>();
                boolean hasDefault = false;
                for (CaseTree ct : t.getCases()) {
                    String label = ct.getExpressions().isEmpty() ? "default" : "case " + text(ct.getExpressions().get(0));
                    if (ct.getExpressions().isEmpty()) hasDefault = true;
                    List<Exit> entry = join(List.of(new Exit(d, label)), fall);
                    if (ct.getStatements() != null) fall = seq(ct.getStatements(), entry);
                    else if (ct.getBody() instanceof StatementTree bs) fall = stmt(bs, entry);
                    else {
                        Cfg.Node n = g.node(Cfg.Type.STMT, text(ct.getBody()), info.lineOf(ct));
                        connect(entry, n);
                        fall = List.of(new Exit(n, ""));
                    }
                }
                ctx.pop();
                List<Exit> out = join(fall, c.breaks);
                if (!hasDefault) out = join(out, List.of(new Exit(d, "no match")));
                return out;
            }
            case TRY: {
                TryTree t = (TryTree) s;
                Cfg.Node tn = g.node(Cfg.Type.STMT, "try", line);
                connect(in, tn);
                List<Exit> out = seq(t.getBlock().getStatements(), List.of(new Exit(tn, "")));
                for (CatchTree c : t.getCatches()) {
                    Cfg.Node cn = g.node(Cfg.Type.STMT, "catch " + c.getParameter().getType(), info.lineOf(c));
                    g.edge(tn, cn, "exception");
                    out = join(out, seq(c.getBlock().getStatements(), List.of(new Exit(cn, ""))));
                }
                if (t.getFinallyBlock() != null) out = seq(t.getFinallyBlock().getStatements(), out);
                return out;
            }
            case EMPTY_STATEMENT:
                return in;
            default: {
                Cfg.Node n = g.node(Cfg.Type.STMT, text(s), line);
                connect(in, n);
                return List.of(new Exit(n, ""));
            }
        }
    }

    private List<Exit> loopBody(Cfg.Node decision, Cfg.Node cont, StatementTree body) {
        return loopBody(decision, cont, body, null);
    }

    /** Body of a loop: true-edge into the body, body exits go back to the 'continue' target. */
    private List<Exit> loopBody(Cfg.Node decision, Cfg.Node cont, StatementTree body, Cfg.Node update) {
        Ctx c = new Ctx(true, cont);
        ctx.push(c);
        List<Exit> exits = stmt(body, List.of(new Exit(decision, "true")));
        ctx.pop();
        connect(exits, cont);
        return join(List.of(new Exit(decision, "false")), c.breaks);
    }
}
