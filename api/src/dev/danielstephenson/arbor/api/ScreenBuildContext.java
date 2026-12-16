package dev.danielstephenson.arbor.api;

import java.util.function.Consumer;

/**
 * What a {@link ClientEvents#onScreenBuilt} listener gets: a game screen whose own widgets were just built
 * (and are rebuilt on every window resize, which runs the listeners again). Mods add to it through this
 * view; no game object is exposed.
 *
 * @since 0.7.0
 */
public interface ScreenBuildContext {
    /** A screen corner a button is stacked from. */
    enum Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    /** Which screen this is. */
    ScreenKind kind();

    /** The screen's width in GUI pixels. */
    int width();

    /** The screen's height in GUI pixels. */
    int height();

    /**
     * Adds a 20 pixel high button at {@code corner}, 4 pixels from the screen edge. Arbor moves it away from the corner,
     * past every widget already on the screen (the game's own, Arbor's Mods button and the buttons other mods added
     * before), so it never overlaps one. Returns false, and adds nothing, when it does not fit on the screen.
     *
     * @param label the button text
     * @param width the button width in GUI pixels (clamped to 20..200)
     * @param onClick runs on the client thread when the button is clicked
     */
    boolean addButton(String label, Corner corner, int width, Consumer<Client> onClick);
}
