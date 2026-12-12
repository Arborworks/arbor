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
