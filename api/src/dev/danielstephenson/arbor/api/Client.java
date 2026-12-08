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

    /** Opens Arbor's Mods screen (client mods, the server's mods, config screens), as the Mods button does. */
    void openModsScreen();

    /**
     * Closes the screen if it is a mod screen (does nothing for the game's own screens). Returns to the
     * screen that was open when the mod screen was opened (the pause menu, the title screen, another mod
     * screen), or to the game when there was none.
     */
    void closeScreen();
}
