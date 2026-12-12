package dev.danielstephenson.arbor.agent;

import java.util.regex.Pattern;

/**
 * Hard bounds of the server-driven screen wire format (docs/design/ui-track.md section 3.3). Checked by
 * {@link UiWire} on both ends: the receiver discards a message over any of them, the sender refuses to
 * build one. A server config may only tighten these, never loosen them.
 */
final class UiWireLimits {
    private UiWireLimits() {}

    /** The highest wire format version this build speaks. */
    static final int VERSION = 1;
    /** Total bytes of one server -> client message (the game allows 1 MiB). */
    static final int MAX_TO_CLIENT = 256 * 1024;
    /** Total bytes of one client -> server event (the game allows 32 KiB). */
    static final int MAX_TO_SERVER = 8 * 1024;
    /** Deepest node nesting (the root is depth 1). */
    static final int MAX_DEPTH = 12;
    /** Most nodes in one screen. */
    static final int MAX_NODES = 2000;
    /** Longest string, in characters. */
    static final int MAX_STRING = 4096;
    /** Longest text field value, in characters (events and initial values). */
    static final int MAX_FIELD_VALUE = 256;
    /** Most options of one cycle or list. */
    static final int MAX_OPTIONS = 500;
    /** Most changes in one update message. */
    static final int MAX_UPDATES = 500;
    /** Most entries of a submit map. */
    static final int MAX_FIELDS = 256;
    /** Most columns of a grid. */
    static final int MAX_GRID_COLUMNS = 16;
    /** Largest pixel size or coordinate. */
    static final int MAX_PIXELS = 4096;
    static final Pattern ID = Pattern.compile("[a-z0-9_.-]{1,64}");
    /** An item id or an image path: a lower-case resource name, optionally namespaced, never a URL or a "..". */
    static final Pattern RESOURCE = Pattern.compile("([a-z0-9_.-]{1,64}:)?[a-z0-9_.\\-/]{1,192}");
}
