package codevision;

import codevision.analysis.*;
import codevision.runtime.CallTree;
import java.util.*;

/** Renders an {@link Analysis} as a Markdown report (used by the CLI and by File > Export). */
public final class ReportWriter {
    public static String markdown(Analysis a) {
        StringBuilder sb = new StringBuilder("# CodeVision report\n\n");
        if (!a.ok()) {
            sb.append("**Syntax errors**\n\n");
            for (String e : a.errors) sb.append("- ").append(e).append('\n');
            return sb.toString();
        }
        ProgramInfo i = a.info;
        sb.append("## Overview\n\n");
        sb.append("| Metric | Value |\n|---|---|\n");
        sb.append("| Source size | ").append(i.sourceBytes).append(" bytes, ").append(i.sourceLines.length).append(" lines |\n");
        sb.append("| Classes / methods | ").append(i.classes.size()).append(" / ").append(i.methods.size()).append(" |\n");
        sb.append("| Loops / branches | ").append(i.loops).append(" / ").append(i.branches).append(" |\n");
        sb.append("| Objects / arrays created (sites) | ").append(i.objectsCreated).append(" / ").append(i.arraysCreated).append(" |\n");
        sb.append("| AST | ").append(a.ast.size()).append(" nodes, height ").append(a.ast.height()).append(" |\n");
        sb.append("| Estimated time / space | ").append(a.complexity.overallTime).append(" / ").append(a.complexity.overallSpace).append(" |\n\n");

        sb.append("## AIVE - recommended views\n\n");
        for (Aive.Recommendation r : a.aive) sb.append("- **").append(r.view()).append("** (score ").append(r.score()).append("): ").append(r.reason()).append('\n');

        sb.append("\n## Line-by-line explanation\n\n");
        for (LineExplainer.Row r : a.explanation)
            sb.append("- **Line ").append(r.line()).append("** `").append(r.code()).append("` - ").append(r.text()).append('\n');

        sb.append("\n## Call graph\n\n");
        for (Map.Entry<String, Set<String>> e : a.callGraph.edges.entrySet())
            sb.append("- ").append(e.getKey()).append(" -> ").append(e.getValue().isEmpty() ? "(none)" : e.getValue()).append('\n');
        sb.append("\nRecursive (Tarjan SCC): ").append(a.callGraph.recursive.isEmpty() ? "none" : a.callGraph.recursive).append('\n');

        sb.append("\n## Control-flow graphs (Mermaid)\n");
        for (Map.Entry<String, Cfg> e : a.cfgs.entrySet())
            sb.append("\n### ").append(e.getKey()).append("\n\n```mermaid\n").append(e.getValue().toMermaid()).append("```\n");

        sb.append("\n## Static memory estimate\n\n| Line | Region | What | Bytes | Note |\n|---|---|---|---|---|\n");
        for (MemoryEstimator.Item m : a.memory.items)
            sb.append("| ").append(m.line()).append(" | ").append(m.region()).append(" | ").append(m.what()).append(" | ")
              .append(m.bytes()).append(m.exact() ? "" : "+").append(" | ").append(m.note()).append(" |\n");
        sb.append("\nStack (all frames, once): ").append(a.memory.stackBytes).append(" B; heap (allocation sites, once): ").append(a.memory.heapBytes).append(" B\n");

        sb.append("\n## Complexity\n\n| Method | Time | Space | Why |\n|---|---|---|---|\n");
        for (ComplexityEstimator.MethodComplexity c : a.complexity.methods)
            sb.append("| ").append(c.method()).append(" | ").append(c.time()).append(" | ").append(c.space()).append(" | ").append(c.reason()).append(" |\n");

        if (a.trace != null) {
            sb.append("\n## Execution\n\n");
            sb.append("- Lines executed (steps): ").append(a.trace.steps.size()).append(a.trace.truncated ? " (truncated)" : "").append('\n');
            sb.append("- Max call-stack depth: ").append(a.trace.maxDepth).append('\n');
            if (a.compiled != null) sb.append("- Bytecode size: ").append(a.compiled.bytecodeBytes).append(" bytes\n");
            if (a.stats != null && a.stats.measured) {
                sb.append("- Bytes actually allocated: ").append(a.stats.allocatedBytes).append('\n');
                sb.append("- Peak heap in use: ").append(a.stats.peakHeapBytes).append(" bytes\n");
                sb.append("- CPU time: ").append(a.stats.cpuNs / 1000).append(" us\n");
            }
            CallTree ct = a.callTree;
            if (ct != null && ct.root != null) {
                sb.append("- Method calls: ").append(ct.calls).append(", call-tree depth ").append(ct.maxDepth).append('\n');
                if (!ct.repeats.isEmpty()) sb.append("- Repeated identical calls (memoization candidates): ").append(ct.repeats).append('\n');
            }
            sb.append("\n### Program output\n\n```\n").append(a.stats != null ? a.stats.stdout : a.trace.output).append("\n```\n");
        }
        return sb.toString();
    }
}
