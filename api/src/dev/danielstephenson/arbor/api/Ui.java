package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.function.Consumer;

/**
 * Factory for the nodes of a declarative UI tree, shown with {@link Client#openScreen(UiScreen)}. The tree is
 * data: build it from a method (called again when you want a different screen), put it in a
 * {@link UiScreen}, and react to clicks and edits with the screen's handlers. The loader maps nodes to the
 * game's own widgets and layouts, so the screen looks and behaves like a game screen (tab focus, Escape,
 * narration).
 *
 * <p>Ids of buttons and text fields must be unique on a screen and match {@code [a-z0-9_.-]{1,64}}; see
 * {@link UiLimits} for the other limits (tree depth, node count, text length).
 *
 * @since 0.7.0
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

    /**
     * A PNG from the mod's own jar, drawn {@code width} by {@code height} GUI pixels (the loader scales it when the
     * PNG has another size). The PNG is read now with {@link ModContext#resource}; a path that is not in the jar, or a
     * PNG over {@link UiLimits#MAX_IMAGE_BYTES} or {@link UiLimits#MAX_IMAGE_SIDE}, shows a magenta placeholder (and is
     * logged once) instead of failing. Needs Arbor 0.7.0 or later.
     *
     * @param path the resource path inside the jar, like {@code assets/arrow.png}
     */
    public static Node image(ModContext context, String path, int width, int height) {
        if (context == null || path == null || path.isEmpty() || path.length() > 200) {
            throw new IllegalArgumentException("image needs a context and a path of 1..200 characters");
        }
        size(width, height);
        byte[] png = context.resource(path);
        return new Node(Node.Kind.IMAGE, null, path, "", 0, width, height, List.of(), 0, 0, 0, 0,
                List.of(), List.of(), 1, png == null ? new byte[0] : png, "", "", "");
    }

    /**
     * A texture the client already has: a vanilla texture ({@code minecraft:textures/gui/title/minecraft.png}) or one
     * from the accepted server resource pack. The id is the texture's path as the game knows it, with its
     * {@code .png}. Unknown ids are drawn by the game as its own missing-texture checkerboard. The texture is drawn at
     * {@code width} by {@code height}, using the top-left {@code width} by {@code height} pixels of the texture as they are
     * (the loader does not scale game textures). Needs Arbor 0.7.0 or later.
     */
    public static Node image(String textureId, int width, int height) {
        if (textureId == null || !textureId.matches(UiLimits.TEXTURE_ID_PATTERN)) {
            throw new IllegalArgumentException("texture id must match " + UiLimits.TEXTURE_ID_PATTERN + ": " + textureId);
        }
        size(width, height);
        return new Node(Node.Kind.IMAGE, null, textureId, "", 0, width, height, List.of(), 0, 0, 0, 0,
                List.of(), List.of(), 0, new byte[0], "", "", "");
    }

    private static void size(int width, int height) {
        if (width < 1 || height < 1 || width > UiLimits.MAX_IMAGE_DISPLAY || height > UiLimits.MAX_IMAGE_DISPLAY) {
            throw new IllegalArgumentException("image size must be 1.." + UiLimits.MAX_IMAGE_DISPLAY + " per side: " + width + "x" + height);
        }
    }

    /** Empty space of the given size in GUI pixels. */
    public static Node spacer(int width, int height) {
        return new Node(Node.Kind.SPACER, null, "", "", 0, 0, 0, List.of()).width(width).height(height);
    }

    /**
     * A drawing area of {@code width} by {@code height} GUI pixels (1 to {@link UiLimits#MAX_CANVAS}). Each frame
     * {@code painter} draws into it through a {@link UiCanvas} whose (0, 0) is the area's top-left corner.
     * Drawing is not clipped to the area. Not clickable.
     */
    public static Node canvas(int width, int height, Consumer<UiCanvas> painter) {
        if (painter == null) {
            throw new IllegalArgumentException("painter is null");
        }
        if (width < 1 || width > UiLimits.MAX_CANVAS || height < 1 || height > UiLimits.MAX_CANVAS) {
            throw new IllegalArgumentException("canvas size must be 1.." + UiLimits.MAX_CANVAS + ": " + width + "x" + height);
        }
        return new Node(Node.Kind.CANVAS, null, "", "", 0, width, height, List.of(), painter);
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
