package dev.danielstephenson.mclathe.api;

import java.util.function.Consumer;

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
}
