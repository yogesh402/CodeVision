package codevision.model;

import java.util.ArrayList;
import java.util.List;

/** A node of the Abstract Syntax Tree shown in the AST tab. */
public final class AstNode {
    public final String kind;
    public final String label;
    public final int line;
    public final List<AstNode> children = new ArrayList<>();

    public AstNode(String kind, String label, int line) {
        this.kind = kind;
        this.label = label;
        this.line = line;
    }

    public int size() {
        int s = 1;
        for (AstNode c : children) s += c.size();
        return s;
    }

    public int height() {
        int h = 0;
        for (AstNode c : children) h = Math.max(h, c.height());
        return h + 1;
    }

    @Override
    public String toString() {
        return label.isEmpty() ? kind : kind + ": " + label;
    }
}
