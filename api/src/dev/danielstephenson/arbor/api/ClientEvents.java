package dev.danielstephenson.arbor.api;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Client event registration. Listeners run on the client's main thread; a listener that throws is
 * logged and skipped. On a dedicated server these never fire.
 */
public interface ClientEvents {
    /** The client finished loading (resources loaded, first screen about to show). */
    void onClientStarted(Consumer<Client> listener);

    /** The title screen is being set up (also after a window resize). */
    void onTitleScreen(Consumer<Client> listener);

    /** At the start of every client tick (20 per second). */
    void onClientTick(Consumer<Client> listener);

    /** When the client begins to stop. */
    void onClientStopping(Consumer<Client> listener);

    /**
     * Every frame the in-game HUD is drawn (not while it is hidden with F1, not on the loading
     * screen), after the hotbar and status effects and before chat and the player list, so those
     * stay on top. Keep it cheap: it runs on the render thread every frame.
     */
    void onHudText(Consumer<HudCanvas> listener);

    /**
     * The client joined a world or server: its level exists and the player is about to appear (also fires
     * when a single-player world opens). Use it to reset per-session state. Not fired for dimension changes; fires again if the server restarts the session
     * (a configuration phase), which has no leave event in between.
     */
    void onJoinWorld(Consumer<Client> listener);

    /** The client left its world or server (disconnect, kick, quit to title). Fires before the title screen shows. */
    void onLeaveWorld(Consumer<Client> listener);

    /**
     * Registers this mod's config screen. Arbor's Mods screen then shows a "Configure" button for the mod;
     * {@code screen} is asked for a fresh {@link ModScreen} on every click. One per mod (a second call replaces it).
     */
    void registerConfigScreen(Supplier<ModScreen> screen);

    /**
     * Registers a key. It shows up in the game's Controls screen under {@code category}, the player can
     * rebind it, the binding is saved with the game's other keys, and {@code onPressed} runs on the client
     * thread once per press (meant for use in the world: with a screen open the game gives the key to the screen). Must be called from
     * {@link ArborMod#onLoad}, before the game builds its options.
     *
     * @param id unique within the mod: lowercase letters, digits, {@code _} and {@code -}
     * @param label what the Controls screen shows for the key
     * @param defaultKey the game's key name without its prefix, in capitals with {@code _} for dots: "G",
     *                   "F7", "RIGHT_BRACKET", "KEYPAD_1", "LEFT" (the game's {@code key.keyboard.right.bracket});
     *                   "NONE" leaves it unbound
     * @param category the heading it is listed under in Controls
     */
    KeyBinding registerKey(String id, String label, String defaultKey, String category, Consumer<Client> onPressed);

    /** Same, with the game's own numeric key code instead of a name. */
    KeyBinding registerKey(String id, String label, int keyCode, String category, Consumer<Client> onPressed);
}
