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

    /** Most options of a cycle, rows of a list, or tabs (tabs: {@link #MAX_TABS}). */
    public static final int MAX_OPTIONS = 256;
    /** Most tabs in one tab bar. */
    public static final int MAX_TABS = 16;
    /** Largest stack count of an item icon. */
    public static final int MAX_ICON_COUNT = 99;
    /** What an item id of an item icon looks like ({@code minecraft:stick}; the namespace is optional). */
    public static final String ITEM_ID_PATTERN = "([a-z0-9_.-]{1,64}:)?[a-z0-9_./-]{1,128}";
}
