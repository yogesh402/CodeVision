package codevision;

import java.nio.file.*;

public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && args[0].equals("--cli")) {
            String src = Files.readString(Path.of(args[1]));
            Analysis a = Analysis.analyze(src);
            if (a.ok() && !(args.length >= 3 && args[2].equals("--static"))) a.runDynamic(2000, 15_000);
            System.out.println(ReportWriter.markdown(a));
            for (String e : a.runErrors) System.out.println("RUN ERROR: " + e);
            if (a.trace != null && !a.trace.error.isBlank()) System.out.println("TRACE NOTES: " + a.trace.error);
            return;
        }
        codevision.ui.MainFrame.launch();
    }
}
