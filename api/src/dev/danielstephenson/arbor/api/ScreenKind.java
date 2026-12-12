package dev.danielstephenson.arbor.api;

/** The game screens a client mod can add widgets to (see {@link ClientEvents#onScreenBuilt}). */
public enum ScreenKind {
    /** The title (main menu) screen. */
    TITLE,
    /** The pause menu (Escape in a world). */
    PAUSE,
    /** The options screen (from the title screen or the pause menu). */
    OPTIONS
}
