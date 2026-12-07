package codevision;

import codevision.analysis.*;
import codevision.model.AstNode;
import codevision.runtime.*;
import java.util.*;

/** Everything CodeVision knows about one program: static results first, dynamic results after a run. */
public final class Analysis {
    public String source;
    public final List<String> errors = new ArrayList<>();
    public ProgramInfo info;
    public AstNode ast;
    public List<LineExplainer.Row> explanation = List.of();
    public final Map<String, Cfg> cfgs = new LinkedHashMap<>();
    public CallGraph callGraph;
    public MemoryEstimator.Report memory;
    public ComplexityEstimator.Report complexity;
    public List<Aive.Recommendation> aive = List.of();

    // dynamic part
    public ProgramCompiler.Result compiled;
    public Trace trace;
    public CallTree callTree;
    public Profiler.Stats stats;
    public final List<String> runErrors = new ArrayList<>();

    public boolean ok() { return errors.isEmpty() && info != null; }

    public static Analysis analyze(String source) {
        Analysis a = new Analysis();
        a.source = source;
        SourceParser.Result pr = SourceParser.parse(source);
        a.errors.addAll(pr.errors);
        if (!pr.ok()) return a;
        a.info = pr.info;
        a.ast = pr.ast;
        a.explanation = LineExplainer.explain(a.info);
        for (ProgramInfo.MethodInfo m : a.info.methods) {
            if (m.tree.getBody() == null) continue;
            String key = m.cls + "." + m.display();
            a.cfgs.put(key, CfgBuilder.build(m, a.info));
        }
        a.callGraph = CallGraph.build(a.info);
        a.memory = MemoryEstimator.estimate(a.info);
        a.complexity = ComplexityEstimator.estimate(a.info, a.callGraph);
        a.aive = Aive.recommend(a.info, a.callGraph);
        return a;
    }

    /** Compiles, traces (JDI) and profiles the program. Blocking: call from a background thread. */
    public void runDynamic(int maxSteps, long timeoutMs) {
        runErrors.clear();
        trace = null; callTree = null; stats = null;
        ProgramCompiler.cleanup(compiled);
        compiled = ProgramCompiler.compile(source, info);
        if (!compiled.ok()) { runErrors.addAll(compiled.errors); return; }
        trace = Tracer.run(compiled, maxSteps, timeoutMs);
        callTree = CallTree.build(trace);
        stats = Profiler.run(compiled, timeoutMs);
        ProgramCompiler.cleanup(compiled);
    }
}
