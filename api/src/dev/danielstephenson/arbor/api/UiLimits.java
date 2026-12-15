package dev.danielstephenson.arbor.api;

/**
 * Hard limits of a UI tree, checked when a {@link UiScreen} is built.
 *
 * @since 0.7.0
 */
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
    /** Largest side of a canvas, in GUI pixels. */
    public static final int MAX_CANVAS = 2048;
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

    /** Largest side of a PNG from a mod jar, in pixels. */
    public static final int MAX_IMAGE_SIDE = 512;
    /** Largest PNG from a mod jar, in bytes. */
    public static final int MAX_IMAGE_BYTES = 256 * 1024;
    /** Largest displayed size of an image on a screen, per side, in GUI pixels. */
    public static final int MAX_IMAGE_DISPLAY = 1024;
    /** Most image nodes on one screen. */
    public static final int MAX_IMAGES_PER_SCREEN = 16;
    /** Most mod-jar textures the loader keeps at once, for all open screens together. */
    public static final int MAX_IMAGES_TOTAL = 64;
    /** What a texture id of an image looks like ({@code minecraft:textures/gui/title/minecraft.png}); the namespace is required. */
    public static final String TEXTURE_ID_PATTERN = "[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,200}";
    /** What a condition of {@code enabledIf}/{@code visibleIf} looks like: a widget id, optionally after {@code !}. */
    public static final String CONDITION_PATTERN = "!?[a-z0-9_.-]{1,64}";
}
