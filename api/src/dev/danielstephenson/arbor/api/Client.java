package dev.danielstephenson.arbor.api;

/**
 * A version-independent view of the running game client.
 *
 * @since 0.1.0
 */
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
     * @since 0.7.0
     */
    default UiHandle openScreen(UiScreen screen) {
        throw new UnsupportedOperationException("Client.openScreen(UiScreen) needs Arbor 0.7.0 or later");
    }

    /** Opens Arbor's Mods screen (client mods, the server's mods, config screens), as the Mods button does. */
    void openModsScreen();

    /**
     * Closes the screen if it is a mod screen (does nothing for the game's own screens). Returns to the
     * screen that was open when the mod screen was opened (the pause menu, the title screen, another mod
     * screen), or to the game when there was none.
     */
    void closeScreen();

    /**
     * A read-only view of the world the player is in, or empty on the title screen or while joining. See
     * {@link ClientWorld} for what it does and does not show. A mod that shows this to the player should first
     * ask {@link #serverPolicy} whether the server allows it.
     *
     * @throws UnsupportedOperationException on a loader older than Arbor 0.7.0
     * @since 0.7.0
     */
    default java.util.Optional<ClientWorld> world() {
        throw new UnsupportedOperationException("Client.world() needs Arbor 0.7.0 or later");
    }

    /**
     * What the server said about a feature (see {@link Network#setFeaturePolicy}), e.g. {@code serverPolicy("minimap")}
     * is {@code "off"} or {@code "surface"}. Empty when the server did not say: it is vanilla, it runs an Arbor
     * without policies, it has no policy for that key, or the client is not connected. A mod that has a policy key
     * should obey it: when the value turns the feature off (or to a level the mod does not have), stop doing it and
     * tell the player that the server turned it off, so it does not look like a bug. The value can change while the
     * player is connected, so ask again each time (it is cheap). Keys and values are lower-case
     * {@code [a-z0-9_.-]}, at most 24 characters.
     *
     * @throws UnsupportedOperationException on a loader older than Arbor 0.7.0
     * @since 0.7.0
     */
    default java.util.Optional<String> serverPolicy(String key) {
        throw new UnsupportedOperationException("Client.serverPolicy(String) needs Arbor 0.7.0 or later");
    }

    /**
     * Creates a {@link LiveImage} of {@code width} by {@code height} pixels (see {@link LiveImageLimits}); {@code name}
     * must be unique among the open live images. Draw it with {@link UiCanvas#liveImage}.
     *
     * @since 0.8.0
     */
    default LiveImage liveImage(String name, int width, int height) {
        throw new UnsupportedOperationException("Client.liveImage needs Arbor 0.8.0 or later");
    }

    /**
     * Whether the key with GLFW key code {@code glfwKey} (e.g. 87 for W, 262 for the right arrow) is held down right
     * now. Works while a mod screen is open; this is how a screen forwards raw key state to a game it shows.
     *
     * @since 0.8.0
     */
    default boolean isKeyDown(int glfwKey) {
        throw new UnsupportedOperationException("Client.isKeyDown needs Arbor 0.8.0 or later");
    }

    /**
     * Whether the mouse button ({@code 0} left, {@code 1} right, {@code 2} middle) is held down right now; other
     * buttons are not tracked by the game and read as {@code false}. There is no scroll polling.
     *
     * @since 0.8.0
     */
    default boolean isMouseDown(int button) {
        throw new UnsupportedOperationException("Client.isMouseDown needs Arbor 0.8.0 or later");
    }
}
