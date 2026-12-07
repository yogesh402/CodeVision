package codevision.analysis;

/** Small text helpers shared by the explainers. */
final class Texts {
    /** One-line form of a syntax tree: no newlines, no trailing ';', no redundant outer parentheses. */
    static String oneLine(Object tree, int max) {
        if (tree == null) return "";
        String s = tree.toString().replaceAll("\\s+", " ").trim();
        if (s.endsWith(";")) s = s.substring(0, s.length() - 1);
        while (s.startsWith("(") && s.endsWith(")") && balanced(s.substring(1, s.length() - 1))) s = s.substring(1, s.length() - 1);
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }

    private static boolean balanced(String s) {
        int d = 0;
        for (char c : s.toCharArray()) {
            if (c == '(') d++;
            else if (c == ')' && --d < 0) return false;
        }
        return d == 0;
    }
}
