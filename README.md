# CodeVision - Code Explanation & Visualization (pure Java)

Paste or open a Java program and CodeVision explains it: syntax tree, line-by-line meaning, flowchart,
call graph, stack/heap diagram, call tree, memory cost, complexity and the real path of execution.

**No external libraries.** Everything uses what ships with the JDK:
`com.sun.source` (parser / AST), `javax.tools` (compiler), JDI `com.sun.jdi` (execution tracing), Swing (GUI).

## Build and run
```
./build.sh              # or build.bat on Windows (JDK 17+ required)
java -jar codevision.jar                          # GUI
java -cp codevision.jar codevision.Main --cli samples/Fibonacci.java            # Markdown report
java -cp codevision.jar codevision.Main --cli samples/Fibonacci.java --static   # no execution
```
Use: Analyze (F5), then Run & Trace (F6). Drag the slider in *Execution Trace* to time-travel.
The program you analyze needs a `public static void main(String[] args)` to be run.

## Architecture
| Package | Role | Key DSA |
|---|---|---|
| `analysis.SourceParser` | lex + parse via javac, builds AST and program facts | tree, DFS (visitor) |
| `analysis.CfgBuilder / Cfg` | control-flow graph per method, layered layout | graph, DFS back-edge detection, longest-path layering |
| `analysis.CallGraph` | call graph, recursion detection, call order | Tarjan SCC, topological order |
| `analysis.LineExplainer` | plain-English line-by-line explanation | tree traversal |
| `analysis.MemoryEstimator` | static byte estimate (stack slots, objects, arrays, strings) | symbol/size tables |
| `analysis.ComplexityEstimator` | heuristic Big-O from loop nesting and recursion shape | pattern analysis |
| `analysis.Aive` | Adaptive Intelligent Visualization Engine: ranks which views fit the code | rule scoring |
| `runtime.Tracer` | runs program under JDI, snapshots stack + heap per executed line | stack, graph (object refs) |
| `runtime.CallTree` | rebuilds the dynamic call tree; finds repeated calls | tree, hash map |
| `runtime.Profiler / Probe` | runs in a 64 MB child JVM; measures bytes really allocated, peak heap, CPU | - |
| `ui.*` | Swing GUI, flowchart / call-graph / stack-heap renderers | BFS (heap columns) |

## Honest limits
* Complexity is a heuristic estimate; it reads loop/recursion shape, not the math.
* Static byte sizes assume a 64-bit HotSpot JVM with compressed references.
* Measured allocation includes small JVM start-up costs (string concat, class loading).
* Trace is capped at 2000 executed lines / 15 s. Single `.java` file with a `main`.
* **Security:** uploaded code runs on your machine in a child JVM with a time and heap limit,
  but it is NOT a security sandbox. Do not run untrusted code; for a public service run it inside Docker.
