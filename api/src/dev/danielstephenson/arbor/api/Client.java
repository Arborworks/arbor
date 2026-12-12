package dev.danielstephenson.arbor.api;

/** A version-independent view of the running game client. */
public interface Client {
    /** Client ticks seen by the loader since start (counted by arbor). */
    long tickCount();

    /** The game object the hook saw (the client, or the title screen), for version-bound mods. */
    Object handle();

    /** Adds a line to the chat window (shown only to this player; nothing is sent to a server). */
    void showMessage(String text);

    /** Shows a line in the action bar (the overlay above the hotbar) for a few seconds. */
    void showActionBar(String text);

    /** Opens a mod screen on top of whatever the player sees; it replaces the current screen. */
    void openScreen(ModScreen screen);

    /**
     * Opens a screen described as a {@link UiScreen} tree (rows, grids, buttons, text fields) on top of whatever
     * the player sees; it replaces the current screen. Returns a handle to change or close it.
     *
     * @throws UnsupportedOperationException on a loader older than Arbor 0.6.0
     */
    default UiHandle openScreen(UiScreen screen) {
        throw new UnsupportedOperationException("Client.openScreen(UiScreen) needs Arbor 0.6.0 or later");
    }

    /** Opens Arbor's Mods screen (client mods, the server's mods, config screens), as the Mods button does. */
    void openModsScreen();

    /**
     * Closes the screen if it is a mod screen (does nothing for the game's own screens). Returns to the
     * screen that was open when the mod screen was opened (the pause menu, the title screen, another mod
     * screen), or to the game when there was none.
     */
    void closeScreen();
}
