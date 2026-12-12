package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Factory for the nodes of a declarative UI tree, shown with {@link Client#openScreen(UiScreen)}. The tree is
 * data: build it from a method (called again when you want a different screen), put it in a
 * {@link UiScreen}, and react to clicks and edits with the screen's handlers. The loader maps nodes to the
 * game's own widgets and layouts, so the screen looks and behaves like a game screen (tab focus, Escape,
 * narration).
 *
 * <p>Ids of buttons and text fields must be unique on a screen and match {@code [a-z0-9_.-]{1,64}}; see
 * {@link UiLimits} for the other limits (tree depth, node count, text length).
 */
public final class Ui {
    private Ui() {}

    /** Children stacked top to bottom, centered. */
    public static Node column(Node... children) {
        return container(Node.Kind.COLUMN, 0, children);
    }

    /** Children side by side, left to right, vertically centered. */
    public static Node row(Node... children) {
        return container(Node.Kind.ROW, 0, children);
    }

    /** Children in reading order, {@code columns} per row; every column is as wide as its widest child. */
    public static Node grid(int columns, Node... children) {
        if (columns < 1 || columns > UiLimits.MAX_GRID_COLUMNS) {
            throw new IllegalArgumentException("grid columns must be 1.." + UiLimits.MAX_GRID_COLUMNS + ": " + columns);
        }
        return container(Node.Kind.GRID, columns, children);
    }

    /**
     * Centers its child in a box. Without {@code width}/{@code height} the box is the whole window, so
     * {@code frame(x)} centers {@code x} on the screen.
     */
    public static Node frame(Node child) {
        return container(Node.Kind.FRAME, 0, child);
    }

    /** A line of text. */
    public static Node label(String text) {
        return new Node(Node.Kind.LABEL, null, text(text), "", 0, 0, 0, List.of());
    }

    /** A button; a click calls the handler registered for {@code id} on the screen. */
    public static Node button(String id, String label) {
        return new Node(Node.Kind.BUTTON, id, text(label), "", 0, 0, 0, List.of());
    }

    /** A text field (an edit box); {@code hint} is shown greyed while it is empty. */
    public static Node textField(String id, String hint, String initial) {
        return new Node(Node.Kind.TEXT_FIELD, id, text(initial), text(hint), 0, 0, 0, List.of());
    }


    /**
     * A slider between {@code min} and {@code max}; the value snaps to {@code min + n * step}. The label is shown
     * with the value ("Quantity: 7"). Read it with {@link UiState#number}, react with
     * {@link UiScreen.Builder#onChange}.
     *
     * @throws IllegalArgumentException when the range, step or initial value make no sense
     */
    public static Node slider(String id, String label, double min, double max, double step, double initial) {
        if (!(Double.isFinite(min) && Double.isFinite(max) && Double.isFinite(step) && Double.isFinite(initial))) {
            throw new IllegalArgumentException("slider numbers must be finite");
        }
        if (min >= max || step <= 0 || step > max - min) {
            throw new IllegalArgumentException("slider needs min < max and 0 < step <= max - min: " + min + ".." + max + " step " + step);
        }
        if (initial < min || initial > max) {
            throw new IllegalArgumentException("slider initial value outside " + min + ".." + max + ": " + initial);
        }
        return new Node(Node.Kind.SLIDER, id, text(label), "", 0, 0, 0, List.of(), min, max, step, initial,
                List.of(), List.of(), 0);
    }

    /** A checkbox with a label. Read it with {@link UiState#flag}. */
    public static Node toggle(String id, String label, boolean initial) {
        return new Node(Node.Kind.TOGGLE, id, text(label), "", 0, 0, 0, List.of(), 0, 0, 0, 0,
                List.of(), List.of(), initial ? 1 : 0);
    }

    /**
     * A button that cycles through {@code options} on click (the mouse wheel too), shown as "label: option". Read the
     * option with {@link UiState#text} and its position with {@link UiState#index}.
     */
    public static Node cycle(String id, String label, List<String> options, int initial) {
        if (options == null || options.isEmpty() || options.size() > UiLimits.MAX_OPTIONS) {
            throw new IllegalArgumentException("cycle needs 1.." + UiLimits.MAX_OPTIONS + " options");
        }
        if (initial < 0 || initial >= options.size()) {
            throw new IllegalArgumentException("cycle initial index outside 0.." + (options.size() - 1) + ": " + initial);
        }
        options.forEach(Ui::text);
        return new Node(Node.Kind.CYCLE, id, text(label), "", 0, 0, 0, List.of(), 0, 0, 0, 0,
                options, List.of(), initial);
    }

    /**
     * A list of rows of which one can be selected by clicking it (the selected row is marked). {@code selected} is the
     * initially selected index, or {@code -1} for none. {@link UiState#text} is the selected row's id (empty for none),
     * {@link UiState#index} its position (-1 for none).
     */
    public static Node list(String id, List<ListItem> items, int selected) {
        if (items == null || items.size() > UiLimits.MAX_OPTIONS) {
            throw new IllegalArgumentException("list needs 0.." + UiLimits.MAX_OPTIONS + " items");
        }
        if (selected < -1 || selected >= items.size()) {
            throw new IllegalArgumentException("list selected index outside -1.." + (items.size() - 1) + ": " + selected);
        }
        List<String> keys = new java.util.ArrayList<>();
        List<String> texts = new java.util.ArrayList<>();
        for (ListItem i : items) {
            if (i == null) {
                throw new IllegalArgumentException("a list item is null");
            }
            keys.add(i.id());
            texts.add(text(i.text()));
        }
        return new Node(Node.Kind.LIST, id, "", "", 0, 0, 0, List.of(), 0, 0, 0, 0, texts, keys, selected);
    }

    /**
     * A row of tab buttons above the content of the selected tab. {@code id} is the id of the tab bar itself:
     * {@link UiState#text} is the selected tab's id. Tab ids are widget ids too (unique on the screen).
     */
    public static Node tabs(String id, Tab... tabs) {
        if (tabs == null || tabs.length == 0 || tabs.length > UiLimits.MAX_TABS) {
            throw new IllegalArgumentException("tabs needs 1.." + UiLimits.MAX_TABS + " tabs");
        }
        List<Node> content = new java.util.ArrayList<>();
        List<String> keys = new java.util.ArrayList<>();
        List<String> titles = new java.util.ArrayList<>();
        for (Tab t : tabs) {
            if (t == null) {
                throw new IllegalArgumentException("a tab is null");
            }
            content.add(t.content());
            keys.add(t.id());
            titles.add(text(t.title()));
        }
        return new Node(Node.Kind.TABS, id, "", "", 0, 0, 0, content, 0, 0, 0, 0, titles, keys, 0);
    }

    /**
     * The icon of a vanilla item (like {@code minecraft:stick}) with a stack count (shown when above 1). An id that is
     * not an item shows a barrier.
     */
    public static Node itemIcon(String itemId, int count) {
        if (itemId == null || !itemId.matches(UiLimits.ITEM_ID_PATTERN)) {
            throw new IllegalArgumentException("item id must match " + UiLimits.ITEM_ID_PATTERN + ": " + itemId);
        }
        if (count < 1 || count > UiLimits.MAX_ICON_COUNT) {
            throw new IllegalArgumentException("item icon count must be 1.." + UiLimits.MAX_ICON_COUNT + ": " + count);
        }
        return new Node(Node.Kind.ITEM_ICON, null, itemId, "", 0, 0, 0, List.of(), 0, 0, 0, 0,
                List.of(), List.of(), count);
    }

    /** Empty space of the given size in GUI pixels. */
    public static Node spacer(int width, int height) {
        return new Node(Node.Kind.SPACER, null, "", "", 0, 0, 0, List.of()).width(width).height(height);
    }

    private static Node container(Node.Kind kind, int columns, Node... children) {
        if (children == null) {
            throw new IllegalArgumentException("children is null");
        }
        for (Node c : children) {
            if (c == null) {
                throw new IllegalArgumentException("a child is null");
            }
        }
        return new Node(kind, null, "", "", columns, 0, 0, List.of(children));
    }

    private static String text(String s) {
        if (s == null) {
            throw new IllegalArgumentException("text is null");
        }
        return s;
    }
}
