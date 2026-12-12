package dev.danielstephenson.arbor.api;

/** Hard limits of a UI tree, checked when a {@link UiScreen} is built. */
public final class UiLimits {
    private UiLimits() {}

    /** Deepest nesting of containers (the root is depth 1). */
    public static final int MAX_DEPTH = 12;
    /** Most nodes in one screen. */
    public static final int MAX_NODES = 2000;
    /** Longest label, button label, hint or initial value, in characters. */
    public static final int MAX_TEXT = 4096;
    /** Longest value a text field holds, in characters. */
    public static final int MAX_FIELD_VALUE = 256;
    /** Most columns of a grid. */
    public static final int MAX_GRID_COLUMNS = 16;
    /** Longest widget id. */
    public static final int MAX_ID = 64;
    /** What a widget id looks like. */
    public static final String ID_PATTERN = "[a-z0-9_.-]{1,64}";
}
