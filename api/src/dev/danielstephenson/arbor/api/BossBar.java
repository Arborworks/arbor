package dev.danielstephenson.arbor.api;

/**
 * A boss bar at the top of the screen. Vanilla clients show it; no client mod is needed. Get one with
 * {@link Server#bossBar(String)}; it shows to nobody until {@link #show(Player)} (or {@link #showToAll()}).
 * Setters return the bar for chaining and push the change to everyone who sees it. Server thread only.
 *
 * @since 0.2.0
 */
public interface BossBar {
    enum Color { PINK, BLUE, RED, GREEN, YELLOW, PURPLE, WHITE }

    /** The bar's shape: smooth, or divided into 6, 10, 12 or 20 notches. */
    enum Style { PROGRESS, NOTCHED_6, NOTCHED_10, NOTCHED_12, NOTCHED_20 }

    /** The id this bar was created with. */
    String id();

    /** Sets the title (plain text). */
    BossBar title(String title);

    /** Fill, 0 (empty) to 1 (full); values outside are clamped. */
    BossBar progress(float progress);

    BossBar color(Color color);

    BossBar style(Style style);

    /** Shows the bar to this player (a player who respawned is shown it again by the loader). */
    BossBar show(Player player);

    BossBar hide(Player player);

    /** Shows the bar to everyone online now. Players who join later do not get it by themselves. */
    BossBar showToAll();

    /** Hides it from everyone; the bar can be shown again. */
    BossBar hideFromAll();

    /** Hides it from everyone and forgets it: {@link Server#bossBar(String)} then makes a new one. */
    void remove();
}
