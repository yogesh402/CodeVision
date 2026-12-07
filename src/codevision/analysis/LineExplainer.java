package codevision.analysis;

import com.sun.source.tree.*;
import com.sun.source.util.TreeScanner;
import java.util.*;

/** Produces a plain-English, line-by-line explanation of the program. */
public final class LineExplainer {
    public record Row(int line, String code, String text) {}

    public static List<Row> explain(ProgramInfo info) {
        Ex ex = new Ex(info);
        ex.scan(info.unit, null);
        List<Row> rows = ex.rows;
        rows.sort(Comparator.comparingInt(Row::line));      // stable: keeps order within a line
        return rows;
    }

    private static final class Ex extends TreeScanner<Void, Void> {
        final ProgramInfo info;
        final List<Row> rows = new ArrayList<>();
        String curMethod = "";
        boolean inMethod;

        Ex(ProgramInfo info) { this.info = info; }

        private String s(Tree t) { return Texts.oneLine(t, 60); }

        private void add(Tree t, String text) {
            int line = info.lineOf(t);
            if (line < 1) return;
            String code = line <= info.sourceLines.length ? info.sourceLines[line - 1].trim() : "";
            rows.add(new Row(line, code, text));
        }

        private int bodyLine(StatementTree st) {
            if (st instanceof BlockTree b && !b.getStatements().isEmpty()) return info.lineOf(b.getStatements().get(0));
            return info.lineOf(st);
        }

        @Override public Void visitClass(ClassTree n, Void v) {
            if (!n.getSimpleName().isEmpty()) {
                long fields = n.getMembers().stream().filter(m -> m instanceof VariableTree).count();
                long methods = n.getMembers().stream().filter(m -> m instanceof MethodTree).count();
                add(n, "Declares " + (n.getKind() == Tree.Kind.INTERFACE ? "interface " : "class ") + "`" + n.getSimpleName()
                        + "` with " + fields + " field(s) and " + methods + " method(s). A class is a blueprint; objects are created from it with `new`.");
            }
            return super.visitClass(n, v);
        }

        @Override public Void visitMethod(MethodTree n, Void v) {
            boolean ctor = n.getName().contentEquals("<init>");
            if (ctor && n.getBody() != null && n.getBody().getStatements().isEmpty() && info.lineOf(n) < 0) return null;
            String name = ctor ? "constructor" : "method `" + n.getName() + "`";
            String ret = ctor ? "" : " returning `" + n.getReturnType() + "`";
            String params = n.getParameters().isEmpty() ? "no parameters"
                    : "parameter(s) " + n.getParameters().stream().map(p -> "`" + p.getType() + " " + p.getName() + "`").reduce((a, b) -> a + ", " + b).orElse("");
            String extra = n.getName().contentEquals("main") ? " This is the program's entry point: the JVM starts execution here." : "";
            add(n, "Defines " + (ctor ? "a " : "") + name + " with " + params + ret
                    + ". Every call creates a new stack frame holding the parameters and local variables." + extra);
            String saved = curMethod; boolean sIn = inMethod;
            curMethod = ctor ? "" : n.getName().toString(); inMethod = true;
            if (n.getBody() != null) scan(n.getBody(), null);
            curMethod = saved; inMethod = sIn;
            return null;
        }

        @Override public Void visitVariable(VariableTree n, Void v) {
            String name = n.getName().toString(), type = n.getType().toString();
            ExpressionTree init = n.getInitializer();
            String where = inMethod ? "local variable" : "field";
            String text;
            if (init == null) {
                text = "Declares " + where + " `" + name + "` of type `" + type + "`; it has no value yet"
                        + (inMethod ? " (must be assigned before use)." : " (defaults to 0, false or null).");
            } else if (init.getKind() == Tree.Kind.NEW_ARRAY) {
                NewArrayTree na = (NewArrayTree) init;
                String size = !na.getDimensions().isEmpty() ? "of size " + s(na.getDimensions().get(0))
                        : na.getInitializers() != null ? "with " + na.getInitializers().size() + " initial element(s)" : "";
                text = "Creates an array `" + type + "` " + size + " on the heap; the reference `" + name + "` is stored in the "
                        + (inMethod ? "stack frame." : "object/class.");
            } else if (init.getKind() == Tree.Kind.NEW_CLASS) {
                text = "Creates a new `" + ((NewClassTree) init).getIdentifier() + "` object on the heap by calling its constructor, "
                        + "and stores a reference to it in `" + name + "` (reference on the stack, object on the heap).";
            } else if (n.getType().getKind() == Tree.Kind.PRIMITIVE_TYPE) {
                text = "Creates " + where + " `" + name + "` (primitive `" + type + "`, stored directly in the " + (inMethod ? "stack frame" : "object") + ") and sets it to `" + s(init) + "`.";
            } else {
                text = "Creates " + where + " `" + name + "` of type `" + type + "` and stores `" + s(init) + "` in it.";
            }
            add(n, text);
            return null;
        }

        @Override public Void visitExpressionStatement(ExpressionStatementTree n, Void v) {
            ExpressionTree e = n.getExpression();
            String text;
            switch (e.getKind()) {
                case ASSIGNMENT -> {
                    AssignmentTree a = (AssignmentTree) e;
                    text = a.getVariable().getKind() == Tree.Kind.ARRAY_ACCESS
                            ? "Evaluates `" + s(a.getExpression()) + "` and stores it into array element `" + s(a.getVariable()) + "`."
                            : "Evaluates `" + s(a.getExpression()) + "` and stores the result in `" + s(a.getVariable()) + "`.";
                }
                case PLUS_ASSIGNMENT, MINUS_ASSIGNMENT, MULTIPLY_ASSIGNMENT, DIVIDE_ASSIGNMENT, REMAINDER_ASSIGNMENT -> {
                    CompoundAssignmentTree a = (CompoundAssignmentTree) e;
                    text = "Updates `" + s(a.getVariable()) + "` by combining its current value with `" + s(a.getExpression()) + "` (`" + s(e) + "`).";
                }
                case POSTFIX_INCREMENT, PREFIX_INCREMENT -> text = "Increases `" + s(((UnaryTree) e).getExpression()) + "` by 1.";
                case POSTFIX_DECREMENT, PREFIX_DECREMENT -> text = "Decreases `" + s(((UnaryTree) e).getExpression()) + "` by 1.";
                case METHOD_INVOCATION -> {
                    MethodInvocationTree mi = (MethodInvocationTree) e;
                    String sel = mi.getMethodSelect().toString();
                    if (sel.startsWith("System.out.print"))
                        text = "Prints `" + s(mi.getArguments().isEmpty() ? null : mi.getArguments().get(0)) + "` to the console" + (sel.endsWith("println") ? " followed by a new line." : ".");
                    else if (sel.equals(curMethod))
                        text = "Recursive call: `" + sel + "(" + mi.getArguments().stream().map(Object::toString).reduce((a, b) -> a + ", " + b).orElse("") + ")` pushes a new stack frame for the same method and runs it to completion before continuing.";
                    else
                        text = "Calls `" + s(mi.getMethodSelect()) + "`. A new stack frame is pushed, the method runs, and control returns here afterwards.";
                }
                default -> text = "Evaluates `" + s(e) + "`.";
            }
            add(n, text);
            return null;
        }

        @Override public Void visitIf(IfTree n, Void v) {
            String els = n.getElseStatement() == null ? "otherwise the block is skipped."
                    : "otherwise the `else` branch (line " + bodyLine(n.getElseStatement()) + ") runs.";
            add(n, "Branch: checks `" + s(n.getCondition()) + "`. If true the block at line " + bodyLine(n.getThenStatement()) + " runs; " + els);
            scan(n.getThenStatement(), null);
            scan(n.getElseStatement(), null);
            return null;
        }

        @Override public Void visitForLoop(ForLoopTree n, Void v) {
            String init = n.getInitializer().stream().map(this::s).reduce((a, b) -> a + ", " + b).orElse("nothing");
            String upd = n.getUpdate().stream().map(this::s).reduce((a, b) -> a + ", " + b).orElse("nothing");
            add(n, "Loop: runs `" + init + "` once, then repeats the body while `" + s(n.getCondition()) + "` is true, running `" + upd + "` after each pass.");
            scan(n.getStatement(), null);
            return null;
        }

        @Override public Void visitEnhancedForLoop(EnhancedForLoopTree n, Void v) {
            add(n, "For-each loop: visits every element of `" + s(n.getExpression()) + "` in order, storing each one in `" + n.getVariable().getName() + "`.");
            scan(n.getStatement(), null);
            return null;
        }

        @Override public Void visitWhileLoop(WhileLoopTree n, Void v) {
            add(n, "While loop: checks `" + s(n.getCondition()) + "` before each pass and repeats the body while it is true.");
            scan(n.getStatement(), null);
            return null;
        }

        @Override public Void visitDoWhileLoop(DoWhileLoopTree n, Void v) {
            scan(n.getStatement(), null);
            add(n, "Do-while loop: the body above always runs once; it repeats while `" + s(n.getCondition()) + "` is true.");
            return null;
        }

        @Override public Void visitReturn(ReturnTree n, Void v) {
            add(n, n.getExpression() == null ? "Ends the method and returns to the caller; its stack frame is popped."
                    : "Evaluates `" + s(n.getExpression()) + "`, ends the method and hands that value back to the caller; the stack frame is popped.");
            return null;
        }

        @Override public Void visitBreak(BreakTree n, Void v) { add(n, "Leaves the nearest loop/switch immediately."); return null; }
        @Override public Void visitContinue(ContinueTree n, Void v) { add(n, "Skips the rest of this loop pass and starts the next one."); return null; }
        @Override public Void visitThrow(ThrowTree n, Void v) { add(n, "Throws `" + s(n.getExpression()) + "`; the stack unwinds until a matching catch block is found."); return null; }

        @Override public Void visitSwitch(SwitchTree n, Void v) {
            add(n, "Switch: compares `" + s(n.getExpression()) + "` with each case label and jumps to the matching one (" + n.getCases().size() + " case(s)).");
            return super.visitSwitch(n, v);
        }

        @Override public Void visitTry(TryTree n, Void v) {
            add(n, "Try block: runs the code inside; if an exception is thrown, a matching `catch` handles it" + (n.getFinallyBlock() != null ? ", and `finally` always runs." : "."));
            return super.visitTry(n, v);
        }
    }
}
