package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * One node of a declarative UI tree (see {@link Ui}). Plain immutable data, no game types: the loader turns
 * the tree into the game's own widgets and layouts. Build nodes with the {@link Ui} factory methods; the
 * {@code width}/{@code height} modifiers return a changed copy.
 *
 * @param kind     what the node is
 * @param id       widget id (buttons and text fields), unique per screen; {@code null} for the rest
 * @param text     label text, button label, or the initial value of a text field
 * @param hint     the greyed hint of an empty text field; empty otherwise
 * @param columns  columns of a grid; {@code 0} for the rest
 * @param width    fixed width in GUI pixels, {@code 0} for the widget's own default
 * @param height   fixed height in GUI pixels, {@code 0} for the widget's own default
 * @param children the children of a container, in order
 */
public record Node(Kind kind, String id, String text, String hint, int columns, int width, int height,
                   List<Node> children) {
    /** The node kinds of the first UI milestone. */
    public enum Kind { COLUMN, ROW, GRID, FRAME, LABEL, BUTTON, TEXT_FIELD, SPACER }

    public Node {
        children = List.copyOf(children);
    }

    /** A copy with a fixed width in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node width(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("width must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, pixels, height, children);
    }

    /** A copy with a fixed height in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node height(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("height must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, width, pixels, children);
    }
}
