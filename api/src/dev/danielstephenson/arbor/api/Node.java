package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.function.Consumer;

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
 *                 item icon: the stack count; image: {@code 1} for an image from a mod jar, {@code 0} for a texture id
 * @param data     image from a mod jar: the PNG bytes (empty when the resource was missing); empty otherwise
 * @param tooltip  text shown while the mouse rests on the node, empty for none
 * @param enabledIf condition naming a widget id (see {@link #enabledIf(String)}), empty for always enabled
 * @param visibleIf condition naming a widget id (see {@link #visibleIf(String)}), empty for always visible
 * @param painter  the drawing callback of a {@link Kind#CANVAS} node, {@code null} for the rest
 * @since 0.7.0
 */
public record Node(Kind kind, String id, String text, String hint, int columns, int width, int height,
                   List<Node> children, double min, double max, double step, double value,
                   List<String> options, List<String> keys, int selected,
                   byte[] data, String tooltip, String enabledIf, String visibleIf,
                   Consumer<UiCanvas> painter) {
    /** The node kinds (the first eight kinds came with U1a, the next six with U1b, {@code IMAGE} with U1c, {@code CANVAS} with U2a). */
    public enum Kind {
        COLUMN, ROW, GRID, FRAME, LABEL, BUTTON, TEXT_FIELD, SPACER,
        SLIDER, TOGGLE, CYCLE, LIST, TABS, ITEM_ICON,
        /** An image (U1c): a texture id ({@code minecraft:textures/...}) or a PNG from a mod jar; {@code text} names it. */
        IMAGE,
        /** A drawing area (U2a): the {@code painter} draws into it every frame, see {@link Ui#canvas}. */
        CANVAS
    }

    public Node {
        children = List.copyOf(children);
        options = List.copyOf(options);
        keys = List.copyOf(keys);
        data = data == null ? NO_BYTES : data;
        tooltip = tooltip == null ? "" : tooltip;
        enabledIf = enabledIf == null ? "" : enabledIf;
        visibleIf = visibleIf == null ? "" : visibleIf;
    }

    private static final byte[] NO_BYTES = new byte[0];

    /** A node without a painter (the 19-argument form from before U2a). */
    public Node(Kind kind, String id, String text, String hint, int columns, int width, int height,
                List<Node> children, double min, double max, double step, double value,
                List<String> options, List<String> keys, int selected,
                byte[] data, String tooltip, String enabledIf, String visibleIf) {
        this(kind, id, text, hint, columns, width, height, children, min, max, step, value, options, keys, selected,
                data, tooltip, enabledIf, visibleIf, null);
    }

    /** A node of the U1b kinds: no image data, tooltip or conditions (the 15-argument form from before U1c). */
    public Node(Kind kind, String id, String text, String hint, int columns, int width, int height,
                List<Node> children, double min, double max, double step, double value,
                List<String> options, List<String> keys, int selected) {
        this(kind, id, text, hint, columns, width, height, children, min, max, step, value, options, keys, selected,
                NO_BYTES, "", "", "");
    }

    /** A node of the U1a kinds: no slider, option or selection data. */
    public Node(Kind kind, String id, String text, String hint, int columns, int width, int height, List<Node> children) {
        this(kind, id, text, hint, columns, width, height, children, 0, 0, 0, 0, List.of(), List.of(), 0,
                NO_BYTES, "", "", "");
    }

    /** Whether the node is an interactive widget that has an id (and a value in {@link UiState}). */
    public boolean hasId() {
        return switch (kind) {
            case BUTTON, TEXT_FIELD, SLIDER, TOGGLE, CYCLE, LIST, TABS -> true;
            default -> false;
        };
    }

    /** A node of the U1a kinds with a painter (a {@link Kind#CANVAS} node, see {@link Ui#canvas}). */
    public Node(Kind kind, String id, String text, String hint, int columns, int width, int height, List<Node> children,
                Consumer<UiCanvas> painter) {
        this(kind, id, text, hint, columns, width, height, children, 0, 0, 0, 0, List.of(), List.of(), 0,
                NO_BYTES, "", "", "", painter);
    }

    /** A copy with a fixed width in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node width(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("width must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, pixels, height, children, min, max, step, value, options, keys, selected,
                data, tooltip, enabledIf, visibleIf, painter);
    }

    /** A copy with a fixed height in GUI pixels (buttons, text fields, spacers and frames honor it). */
    public Node height(int pixels) {
        if (pixels < 0 || pixels > 4096) {
            throw new IllegalArgumentException("height must be 0..4096: " + pixels);
        }
        return new Node(kind, id, text, hint, columns, width, pixels, children, min, max, step, value, options, keys, selected,
                data, tooltip, enabledIf, visibleIf, painter);
    }

    /**
     * A copy with a tooltip: the text appears after the mouse rests on the node (for a container, on any widget in
     * it). An empty text removes it. Wrap with {@code \n} for lines.
     */
    public Node tooltip(String text) {
        if (text == null || text.length() > UiLimits.MAX_TEXT) {
            throw new IllegalArgumentException("tooltip must be 0.." + UiLimits.MAX_TEXT + " characters");
        }
        return new Node(kind, id, this.text, hint, columns, width, height, children, min, max, step, value, options, keys, selected,
                data, text, enabledIf, visibleIf, painter);
    }

    /**
     * A copy that is enabled only while the condition holds. The condition is the id of a widget on the same screen,
     * optionally with a leading {@code !} to negate: a toggle holds when ticked, any other widget holds when its
     * value (see {@link UiState#text}) is not empty, {@code false} or {@code 0}. Checked again on every change of
     * a widget. An empty string removes the condition; for a container it applies to every widget inside.
     */
    public Node enabledIf(String condition) {
        UiScreen.checkConditionSyntax(condition);
        return new Node(kind, id, text, hint, columns, width, height, children, min, max, step, value, options, keys, selected,
                data, tooltip, condition, visibleIf, painter);
    }

    /** Like {@link #enabledIf(String)}, but the node is hidden (not drawn, not clickable) while the condition fails; its space stays. */
    public Node visibleIf(String condition) {
        UiScreen.checkConditionSyntax(condition);
        return new Node(kind, id, text, hint, columns, width, height, children, min, max, step, value, options, keys, selected,
                data, tooltip, enabledIf, condition, painter);
    }
}
