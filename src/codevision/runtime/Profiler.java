package codevision.runtime;

import java.io.*;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Runs the program in a separate, memory-limited JVM and reads back real runtime measurements. */
public final class Profiler {
    public static final class Stats {
        public String stdout = "", stderr = "";
        public long allocatedBytes = -1, cpuNs, wallNs, peakHeapBytes;
        public boolean timedOut, measured;
        public int exitCode;
    }

    public static Stats run(ProgramCompiler.Result prog, long timeoutMs) {
        Stats st = new Stats();
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            String tool = Path.of(Probe.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
            ProcessBuilder pb = new ProcessBuilder(java, "-Xmx64m", "-Xss1m", "-cp",
                    prog.dir + File.pathSeparator + tool, "codevision.runtime.Probe", prog.mainClass);
            Process p = pb.start();
            p.getOutputStream().close();
            StringBuilder out = new StringBuilder(), err = new StringBuilder();
            Thread a = pump(p.getInputStream(), out), b = pump(p.getErrorStream(), err);
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                st.timedOut = true;
                p.destroyForcibly();
            } else st.exitCode = p.exitValue();
            a.join(500); b.join(500);
            String o = out.toString();
            int i = o.indexOf(Probe.MARK);
            if (i >= 0) {
                for (String kv : o.substring(i + Probe.MARK.length()).trim().split(";")) {
                    String[] x = kv.split("=");
                    long v = Long.parseLong(x[1].trim());
                    switch (x[0]) {
                        case "allocated" -> st.allocatedBytes = v;
                        case "cpuNs" -> st.cpuNs = v;
                        case "wallNs" -> st.wallNs = v;
                        case "peakHeap" -> st.peakHeapBytes = v;
                    }
                }
                st.measured = true;
                o = o.substring(0, i).replaceAll("\\R$", "");
            }
            st.stdout = o;
            st.stderr = err.toString();
        } catch (Exception e) {
            st.stderr = "Profiler error: " + e;
        }
        return st;
    }

    private static Thread pump(InputStream in, StringBuilder sb) {
        Thread t = new Thread(() -> {
            try (Reader r = new InputStreamReader(in)) {
                char[] buf = new char[1024];
                int n;
                while ((n = r.read(buf)) > 0) synchronized (sb) { if (sb.length() < 100_000) sb.append(buf, 0, n); }
            } catch (IOException ignored) { }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }
}
