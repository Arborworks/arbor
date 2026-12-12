package dev.danielstephenson.arbor.api;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * A screen described as a {@link Node} tree plus handlers, opened with {@link Client#openScreen(UiScreen)}.
 * Immutable; build it with {@link #builder(String)}. Unlike {@link ModScreen} (one centered column), the
 * tree can nest rows, grids and frames. The screen closes with Escape or {@link UiHandle#close()}.
 *
 * <p>Handlers run on the client thread, are wrapped like every mod callback (an exception is logged and
 * skipped) and must not block.
 */
public final class UiScreen {
    private static final Pattern ID = Pattern.compile(UiLimits.ID_PATTERN);

    private final String title;
    private final Node root;
    private final Map<String, BiConsumer<Client, UiState>> clicks;
    private final Map<String, BiConsumer<Client, UiState>> changes;

    private UiScreen(Builder b) {
        this.title = b.title;
        this.root = b.root;
        this.clicks = Map.copyOf(b.clicks);
        this.changes = Map.copyOf(b.changes);
    }

    /** The title, drawn at the top of the screen. */
    public String title() {
        return title;
    }

    /** The root of the tree. */
    public Node root() {
        return root;
    }

    /** The click handler of button {@code id}, or {@code null}. */
    public BiConsumer<Client, UiState> clickHandler(String id) {
        return clicks.get(id);
    }

    /** The change handler of widget {@code id} (any kind but button), or {@code null}. */
    public BiConsumer<Client, UiState> changeHandler(String id) {
        return changes.get(id);
    }

    /** A builder for a screen with this title. */
    public static Builder builder(String title) {
        if (title == null) {
            throw new IllegalArgumentException("screen title is null");
        }
        return new Builder(title);
    }

    /**
     * Checks a tree against {@link UiLimits} and the id rules and returns the widget ids in tree order (buttons,
     * text fields, sliders, toggles, cycles, lists and tab bars, mapped to their kind). Tab ids count toward
     * uniqueness but are not in the result.
     *
     * @throws IllegalArgumentException when the tree is too deep or large, has too long a text, an id that does
     *                                  not match {@link UiLimits#ID_PATTERN}, or an id used twice
     */
    public static Map<String, Node.Kind> validate(Node root) {
        if (root == null) {
            throw new IllegalArgumentException("root is null");
        }
        Map<String, Node.Kind> ids = new LinkedHashMap<>();
        int[] count = {0};
        walk(root, 1, count, ids, new HashSet<>());
        return ids;
    }

    private static void walk(Node n, int depth, int[] count, Map<String, Node.Kind> ids, Set<String> used) {
        if (depth > UiLimits.MAX_DEPTH) {
            throw new IllegalArgumentException("UI tree deeper than " + UiLimits.MAX_DEPTH + " levels");
        }
        if (++count[0] > UiLimits.MAX_NODES) {
            throw new IllegalArgumentException("UI tree has more than " + UiLimits.MAX_NODES + " nodes");
        }
        for (String s : List.of(n.text(), n.hint())) {
            if (s.length() > UiLimits.MAX_TEXT) {
                throw new IllegalArgumentException("UI text longer than " + UiLimits.MAX_TEXT + " characters");
            }
        }
        if (n.kind() == Node.Kind.TEXT_FIELD && n.text().length() > UiLimits.MAX_FIELD_VALUE) {
            throw new IllegalArgumentException("text field value longer than " + UiLimits.MAX_FIELD_VALUE + " characters");
        }
        if (n.hasId()) {
            claim(n.id(), used);
            ids.put(n.id(), n.kind());
        }
        for (String o : n.options()) {
            if (o.length() > UiLimits.MAX_TEXT) {
                throw new IllegalArgumentException("UI text longer than " + UiLimits.MAX_TEXT + " characters");
            }
        }
        switch (n.kind()) {
            case LIST -> {
                Set<String> rows = new HashSet<>();
                for (String key : n.keys()) {
                    if (!ID.matcher(key).matches() || !rows.add(key)) {
                        throw new IllegalArgumentException("list item id must be unique and match " + UiLimits.ID_PATTERN + ": " + key);
                    }
                }
            }
            case TABS -> n.keys().forEach(key -> claim(key, used));
            default -> { }
        }
        for (Node c : n.children()) {
            walk(c, depth + 1, count, ids, used);
        }
    }

    private static void claim(String id, Set<String> used) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("widget id must match " + UiLimits.ID_PATTERN + ": " + id);
        }
        if (!used.add(id)) {
            throw new IllegalArgumentException("duplicate widget id: " + id);
        }
    }

    /** Builds a {@link UiScreen}. */
    public static final class Builder {
        private final String title;
        private Node root;
        private final Map<String, BiConsumer<Client, UiState>> clicks = new LinkedHashMap<>();
        private final Map<String, BiConsumer<Client, UiState>> changes = new LinkedHashMap<>();

        private Builder(String title) {
            this.title = title;
        }

        /** The tree to show. */
        public Builder root(Node root) {
            this.root = root;
            return this;
        }

        /** Runs when button {@code id} is clicked. */
        public Builder onClick(String id, BiConsumer<Client, UiState> handler) {
            return put(clicks, id, handler);
        }

        /**
         * Runs when the value of widget {@code id} changes: a text field's text (typing, paste, or {@link UiState#set}),
         * a slider, toggle, cycle, list selection or the selected tab (by the player or through {@link UiState}).
         */
        public Builder onChange(String id, BiConsumer<Client, UiState> handler) {
            return put(changes, id, handler);
        }

        private Builder put(Map<String, BiConsumer<Client, UiState>> into, String id, BiConsumer<Client, UiState> h) {
            if (id == null || h == null) {
                throw new IllegalArgumentException("handler needs an id and a callback");
            }
            into.put(id, h);
            return this;
        }

        /**
         * Validates the tree (see {@link UiScreen#validate}) and that every handler names a widget of the right kind.
         *
         * @throws IllegalArgumentException on any problem
         */
        public UiScreen build() {
            Map<String, Node.Kind> ids = validate(root);
            Set<String> seen = new HashSet<>();
            for (String id : clicks.keySet()) {
                if (ids.get(id) != Node.Kind.BUTTON || !seen.add(id)) {
                    throw new IllegalArgumentException("onClick: no button with id " + id);
                }
            }
            for (String id : changes.keySet()) {
                Node.Kind kind = ids.get(id);
                if (kind == null || kind == Node.Kind.BUTTON) {
                    throw new IllegalArgumentException("onChange: no text field, slider, toggle, cycle, list or tabs with id " + id);
                }
            }
            return new UiScreen(this);
        }
    }
}
