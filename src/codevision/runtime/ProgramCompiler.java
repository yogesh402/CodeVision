package codevision.runtime;

import codevision.analysis.ProgramInfo;
import javax.tools.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Compiles the user's source (with debug info) into a temp directory so it can be traced and run. */
public final class ProgramCompiler {
    public static final class Result {
        public Path dir;
        public String mainClass;                        // fully qualified binary name
        public final List<String> errors = new ArrayList<>();
        public final Set<String> classNames = new LinkedHashSet<>();
        public long bytecodeBytes;
        public boolean ok() { return errors.isEmpty() && mainClass != null; }
    }

    public static Result compile(String source, ProgramInfo info) {
        Result r = new Result();
        if (info.mainClassBinary == null) {
            r.errors.add("No `public static void main(String[] args)` method found, so the program cannot be run.");
            return r;
        }
        try {
            r.dir = Files.createTempDirectory("codevision");
            Path file = r.dir.resolve(info.fileName + ".java");
            Files.writeString(file, source, StandardCharsets.UTF_8);
            JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
            DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
            try (StandardJavaFileManager fm = jc.getStandardFileManager(diags, null, StandardCharsets.UTF_8)) {
                boolean ok = jc.getTask(null, fm, diags, List.of("-g", "-proc:none", "-d", r.dir.toString()), null,
                        fm.getJavaFileObjects(file)).call();
                for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics())
                    if (d.getKind() == Diagnostic.Kind.ERROR)
                        r.errors.add("line " + d.getLineNumber() + ": " + d.getMessage(Locale.ENGLISH));
                if (!ok && r.errors.isEmpty()) r.errors.add("Compilation failed.");
            }
            if (r.errors.isEmpty()) {
                try (Stream<Path> s = Files.walk(r.dir)) {
                    for (Path p : (Iterable<Path>) s.filter(x -> x.toString().endsWith(".class"))::iterator) {
                        String rel = r.dir.relativize(p).toString().replace('/', '.').replace('\\', '.');
                        r.classNames.add(rel.substring(0, rel.length() - ".class".length()));
                        r.bytecodeBytes += Files.size(p);
                    }
                }
                r.mainClass = (info.packageName.isEmpty() ? "" : info.packageName + ".") + info.mainClassBinary;
            }
        } catch (IOException e) {
            r.errors.add("I/O error: " + e.getMessage());
        }
        return r;
    }

    public static void cleanup(Result r) {
        if (r == null || r.dir == null) return;
        try (Stream<Path> s = Files.walk(r.dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) { }
    }
}
