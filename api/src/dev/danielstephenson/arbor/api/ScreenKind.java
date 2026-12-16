package dev.danielstephenson.arbor.api;

/**
 * The game screens a client mod can add widgets to (see {@link ClientEvents#onScreenBuilt}).
 *
 * @since 0.7.0
 */
public enum ScreenKind {
    /** The title (main menu) screen. */
    TITLE,
    /** The pause menu (Escape in a world). */
    PAUSE,
    /** The options screen (from the title screen or the pause menu). */
    OPTIONS
}
