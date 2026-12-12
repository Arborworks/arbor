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
 * @param children the children of a container, in order; for {@link Kind#TABS} the content of each tab
 * @param min      slider: lowest value
 * @param max      slider: highest value
 * @param step     slider: values snap to {@code min + n * step}
 * @param value    slider: the initial value
 * @param options  cycle: the option texts; list: the row texts; tabs: the tab titles
 * @param keys     list: the row ids; tabs: the tab ids (parallel to {@code options}); empty otherwise
 * @param selected cycle/list/tabs: the initially selected index (a list may be {@code -1}); toggle: {@code 1} when on;
 *                 item icon: the stack count
 */
public record Node(Kind kind, String id, String text, String hint, int columns, int width, int height,
                   List<Node> children, double min, double max, double step, double value,
                   List<String> options, List<String> keys, int selected) {
    /** The node kinds (the first four widget kinds came with U1a, the rest with U1b). */
    public enum Kind {
        COLUMN, ROW, GRID, FRAME, LABEL, BUTTON, TEXT_FIELD, SPACER,
        SLIDER, TOGGLE, CYCLE, LIST, TABS, ITEM_ICON
    }

    public Node {
        children = List.copyOf(children);
        options = List.copyOf(options);
        keys = List.copyOf(keys);
    }

    /** A node of the U1a kinds: no slider, option or selection data. */
    public Node(Kind kind, String id, String text, String hint, int columns, int width, int height, List<Node> children) {
        this(kind, id, text, hint, columns, width, height, children, 0, 0, 0, 0, List.of(), List.of(), 0);
    }

    /** Whether the node is an interactive widget that has an id (and a value in {@link UiState}). */
    public boolean hasId() {
        return switch (kind) {
            case BUTTON, TEXT_FIELD, SLIDER, TOGGLE, CYCLE, LIST, TABS -> true;
            default -> false;
        };
    }

    /** A copy with a fixed width in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node width(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("width must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, pixels, height, children, min, max, step, value, options, keys, selected);
    }

    /** A copy with a fixed height in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node height(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("height must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, width, pixels, children, min, max, step, value, options, keys, selected);
    }
}
