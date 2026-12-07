package codevision.analysis;

import codevision.model.AstNode;
import com.sun.source.tree.*;
import com.sun.source.util.*;
import javax.lang.model.element.Modifier;
import javax.tools.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Lexing + parsing using the JDK's own compiler front-end (com.sun.source).
 * Produces (1) the AST for display and (2) a {@link ProgramInfo} with facts about the program.
 */
public final class SourceParser {

    public static final class Result {
        public ProgramInfo info;
        public AstNode ast;
        public final List<String> errors = new ArrayList<>();
        public boolean ok() { return errors.isEmpty() && ast != null; }
    }

    private static final Map<Tree.Kind, String> OPS = new HashMap<>();
    static {
        Object[][] t = {
            {Tree.Kind.PLUS, "+"}, {Tree.Kind.MINUS, "-"}, {Tree.Kind.MULTIPLY, "*"}, {Tree.Kind.DIVIDE, "/"},
            {Tree.Kind.REMAINDER, "%"}, {Tree.Kind.LESS_THAN, "<"}, {Tree.Kind.GREATER_THAN, ">"},
            {Tree.Kind.LESS_THAN_EQUAL, "<="}, {Tree.Kind.GREATER_THAN_EQUAL, ">="}, {Tree.Kind.EQUAL_TO, "=="},
            {Tree.Kind.NOT_EQUAL_TO, "!="}, {Tree.Kind.CONDITIONAL_AND, "&&"}, {Tree.Kind.CONDITIONAL_OR, "||"},
            {Tree.Kind.ASSIGNMENT, "="}, {Tree.Kind.PLUS_ASSIGNMENT, "+="}, {Tree.Kind.MINUS_ASSIGNMENT, "-="},
            {Tree.Kind.MULTIPLY_ASSIGNMENT, "*="}, {Tree.Kind.DIVIDE_ASSIGNMENT, "/="},
            {Tree.Kind.POSTFIX_INCREMENT, "x++"}, {Tree.Kind.POSTFIX_DECREMENT, "x--"},
            {Tree.Kind.PREFIX_INCREMENT, "++x"}, {Tree.Kind.PREFIX_DECREMENT, "--x"},
            {Tree.Kind.LOGICAL_COMPLEMENT, "!"}, {Tree.Kind.UNARY_MINUS, "-x"},
        };
        for (Object[] o : t) OPS.put((Tree.Kind) o[0], (String) o[1]);
    }

    public static Result parse(String source) {
        Result r = new Result();
        JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
        if (jc == null) {
            r.errors.add("No Java compiler found. Run CodeVision with a JDK (not a JRE).");
            return r;
        }
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        JavaFileObject fo = new SimpleJavaFileObject(URI.create("string:///Main.java"), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignore) { return source; }
        };
        try {
            JavacTask task = (JavacTask) jc.getTask(null, null, diags, List.of("-proc:none"), null, List.of(fo));
            Iterator<? extends CompilationUnitTree> it = task.parse().iterator();
            for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics())
                if (d.getKind() == Diagnostic.Kind.ERROR)
                    r.errors.add("line " + d.getLineNumber() + ": " + d.getMessage(Locale.ENGLISH));
            if (!it.hasNext() || !r.errors.isEmpty()) return r;

            CompilationUnitTree unit = it.next();
            ProgramInfo info = new ProgramInfo();
            info.unit = unit;
            info.positions = Trees.instance(task).getSourcePositions();
            info.sourceLines = source.split("\\R", -1);
            info.sourceBytes = source.getBytes(StandardCharsets.UTF_8).length;
            if (unit.getPackageName() != null) info.packageName = unit.getPackageName().toString();

            new Collector(info).scan(unit, null);
            pickNames(info);

            AstNode holder = new AstNode("ROOT", "", 0);
            new AstBuilder(info).scan(unit, holder);
            r.ast = holder.children.isEmpty() ? null : holder.children.get(0);
            r.info = info;
        } catch (Exception e) {
            r.errors.add("Parser failure: " + e);
        }
        return r;
    }

    private static void pickNames(ProgramInfo info) {
        for (ProgramInfo.ClassInfo c : info.classes) {
            if (c.isTopLevel && c.isPublic) info.publicClass = c.name;
        }
        for (ProgramInfo.MethodInfo m : info.methods) {
            if (m.name.equals("main") && m.isStatic && m.params.size() == 1
                    && m.params.get(0).type.replace(" ", "").matches("String(\\[\\]|\\.\\.\\.)")) {
                ProgramInfo.ClassInfo c = info.classNamed(m.cls);
                if (c != null && info.mainClassBinary == null) info.mainClassBinary = c.binaryName;
            }
        }
        if (info.publicClass != null) info.fileName = info.publicClass;
        else if (info.mainClassBinary != null) info.fileName = info.mainClassBinary.split("\\$")[0];
        else if (!info.classes.isEmpty()) info.fileName = info.classes.get(0).name;
    }

    // ---------------------------------------------------------------- AST builder
    private static final class AstBuilder extends TreeScanner<Void, AstNode> {
        private final ProgramInfo info;
        AstBuilder(ProgramInfo info) { this.info = info; }

        @Override
        public Void scan(Tree t, AstNode parent) {
            if (t == null || t.getKind() == Tree.Kind.MODIFIERS) return null;
            AstNode node = new AstNode(t.getKind().name(), label(t), Math.max(info.lineOf(t), 0));
            parent.children.add(node);
            return super.scan(t, node);
        }

        private String label(Tree t) {
            switch (t.getKind()) {
                case CLASS: case INTERFACE: case ENUM: case RECORD:
                    return ((ClassTree) t).getSimpleName().toString();
                case METHOD: {
                    MethodTree m = (MethodTree) t;
                    return m.getName() + "(" + m.getParameters().stream()
                            .map(p -> p.getType() + " " + p.getName()).collect(Collectors.joining(", ")) + ")";
                }
                case VARIABLE: {
                    VariableTree v = (VariableTree) t;
                    return v.getType() + " " + v.getName();
                }
                case IDENTIFIER: return ((IdentifierTree) t).getName().toString();
                case MEMBER_SELECT: return "." + ((MemberSelectTree) t).getIdentifier();
                case PRIMITIVE_TYPE: return ((PrimitiveTypeTree) t).getPrimitiveTypeKind().toString().toLowerCase();
                case STRING_LITERAL: return "\"" + ((LiteralTree) t).getValue() + "\"";
                case INT_LITERAL: case LONG_LITERAL: case FLOAT_LITERAL: case DOUBLE_LITERAL:
                case BOOLEAN_LITERAL: case CHAR_LITERAL: case NULL_LITERAL:
                    return String.valueOf(((LiteralTree) t).getValue());
                default: return OPS.getOrDefault(t.getKind(), "");
            }
        }
    }

    // ---------------------------------------------------------------- fact collector
    private static final Pattern LOG_LOOP = Pattern.compile(
            "(\\*=|/=|>>=|<<=|>>>=)\\s*\\d+|=\\s*[^;=]*[/*]\\s*2\\b|>>\\s*1\\b|<<\\s*1\\b");

    private static final class Collector extends TreeScanner<Void, Void> {
        private final ProgramInfo info;
        private final Deque<ProgramInfo.ClassInfo> classStack = new ArrayDeque<>();
        private ProgramInfo.MethodInfo cur;
        private int depth, lin, log;

        Collector(ProgramInfo info) { this.info = info; }

        @Override public Void visitClass(ClassTree node, Void v) {
            ProgramInfo.ClassInfo c = new ProgramInfo.ClassInfo();
            c.name = node.getSimpleName().toString();
            c.line = info.lineOf(node);
            c.isPublic = node.getModifiers().getFlags().contains(Modifier.PUBLIC);
            c.isTopLevel = classStack.isEmpty();
            c.binaryName = classStack.isEmpty() ? c.name : classStack.peek().binaryName + "$" + c.name;
            if (!c.name.isEmpty()) {
                info.classes.add(c);
                for (Tree m : node.getMembers()) {
                    if (m instanceof VariableTree vt) {
                        ProgramInfo.Field f = new ProgramInfo.Field();
                        f.name = vt.getName().toString();
                        f.type = vt.getType().toString();
                        f.line = info.lineOf(vt);
                        f.isStatic = vt.getModifiers().getFlags().contains(Modifier.STATIC);
                        c.fields.add(f);
                        info.names.add(f.name);
                        info.typesUsed.add(baseType(f.type));
                    }
                }
                classStack.push(c);
                super.visitClass(node, v);
                classStack.pop();
            } else {
                super.visitClass(node, v);
            }
            return null;
        }

        @Override public Void visitMethod(MethodTree node, Void v) {
            if (classStack.isEmpty()) return null;
            ProgramInfo.MethodInfo m = new ProgramInfo.MethodInfo();
            m.cls = classStack.peek().name;
            m.isConstructor = node.getName().contentEquals("<init>");
            m.name = m.isConstructor ? m.cls : node.getName().toString();
            m.line = info.lineOf(node);
            m.tree = node;
            m.isStatic = node.getModifiers().getFlags().contains(Modifier.STATIC);
            m.returnType = node.getReturnType() == null ? "" : node.getReturnType().toString();
            m.paramText = node.getParameters().stream().map(p -> p.getType() + " " + p.getName())
                    .collect(Collectors.joining(", "));
            for (VariableTree p : node.getParameters()) {
                m.params.add(new ProgramInfo.Var(p.getName().toString(), p.getType().toString(), info.lineOf(p)));
                info.names.add(p.getName().toString());
            }
            info.methods.add(m);
            ProgramInfo.MethodInfo saved = cur;
            cur = m; depth = 0; lin = 0; log = 0;
            if (node.getBody() != null) scan(node.getBody(), null);
            cur = saved;
            return null;
        }

        @Override public Void visitVariable(VariableTree node, Void v) {
            if (cur != null) {
                cur.locals.add(new ProgramInfo.Var(node.getName().toString(), node.getType().toString(), info.lineOf(node)));
                String n = node.getName().toString().toLowerCase();
                if (n.contains("memo") || n.equals("dp") || n.contains("cache")) cur.usesMemo = true;
            }
            info.names.add(node.getName().toString());
            if (node.getType() != null) info.typesUsed.add(baseType(node.getType().toString()));
            return super.visitVariable(node, v);
        }

        private void loop(Tree node, String headText, Runnable body) {
            info.loops++;
            if (cur == null) { body.run(); return; }
            cur.loops++;
            depth++;
            boolean isLog = LOG_LOOP.matcher(headText).find();
            if (isLog) log++; else lin++;
            cur.maxLoopDepth = Math.max(cur.maxLoopDepth, depth);
            if (lin > cur.maxLinear || (lin == cur.maxLinear && log > cur.maxLog)) { cur.maxLinear = lin; cur.maxLog = log; }
            body.run();
            if (isLog) log--; else lin--;
            depth--;
        }

        @Override public Void visitForLoop(ForLoopTree n, Void v) {
            String head = (n.getCondition() == null ? "" : n.getCondition().toString()) + " "
                    + n.getUpdate().stream().map(Object::toString).collect(Collectors.joining(" "));
            loop(n, head, () -> super.visitForLoop(n, v));
            return null;
        }
        @Override public Void visitEnhancedForLoop(EnhancedForLoopTree n, Void v) {
            loop(n, "", () -> super.visitEnhancedForLoop(n, v));
            return null;
        }
        @Override public Void visitWhileLoop(WhileLoopTree n, Void v) {
            loop(n, n.toString(), () -> super.visitWhileLoop(n, v));
            return null;
        }
        @Override public Void visitDoWhileLoop(DoWhileLoopTree n, Void v) {
            loop(n, n.toString(), () -> super.visitDoWhileLoop(n, v));
            return null;
        }

        @Override public Void visitIf(IfTree n, Void v) { branch(); return super.visitIf(n, v); }
        @Override public Void visitSwitch(SwitchTree n, Void v) { branch(); return super.visitSwitch(n, v); }
        @Override public Void visitConditionalExpression(ConditionalExpressionTree n, Void v) { branch(); return super.visitConditionalExpression(n, v); }
        private void branch() { info.branches++; if (cur != null) cur.branches++; }

        @Override public Void visitMethodInvocation(MethodInvocationTree n, Void v) {
            if (cur != null) {
                ExpressionTree sel = n.getMethodSelect();
                String name, qual = null;
                if (sel instanceof IdentifierTree id) name = id.getName().toString();
                else if (sel instanceof MemberSelectTree ms) { name = ms.getIdentifier().toString(); qual = ms.getExpression().toString(); }
                else name = sel.toString();
                String args = n.getArguments().stream().map(Object::toString).collect(Collectors.joining(", "));
                cur.calls.add(new ProgramInfo.Call(name, qual, args, info.lineOf(n)));
                if (name.equals(cur.name) && (qual == null || qual.equals("this") || qual.equals(cur.cls))) cur.selfCalls++;
            }
            return super.visitMethodInvocation(n, v);
        }

        @Override public Void visitNewClass(NewClassTree n, Void v) {
            info.objectsCreated++;
            info.typesUsed.add(baseType(n.getIdentifier().toString()));
            return super.visitNewClass(n, v);
        }
        @Override public Void visitNewArray(NewArrayTree n, Void v) { info.arraysCreated++; return super.visitNewArray(n, v); }
        @Override public Void visitArrayAccess(ArrayAccessTree n, Void v) { info.arrayAccesses++; return super.visitArrayAccess(n, v); }

        @Override public Void visitBinary(BinaryTree n, Void v) {
            Tree.Kind k = n.getKind();
            boolean cmp = k == Tree.Kind.LESS_THAN || k == Tree.Kind.GREATER_THAN
                    || k == Tree.Kind.LESS_THAN_EQUAL || k == Tree.Kind.GREATER_THAN_EQUAL;
            if (cmp && cur != null && (n.getLeftOperand() instanceof ArrayAccessTree || n.getRightOperand() instanceof ArrayAccessTree))
                cur.arrayCompares++;
            return super.visitBinary(n, v);
        }
    }

    static String baseType(String t) {
        int i = t.indexOf('<');
        if (i >= 0) t = t.substring(0, i);
        return t.replace("[]", "").trim();
    }
}
