package dev.danielstephenson.mclathe.api;

/**
 * Draws text on the in-game HUD for one frame. Coordinates are GUI pixels (after the GUI scale),
 * from the top-left corner. Only valid inside the listener call.
 */
public interface HudCanvas {
    int width();

    int height();

    /**
     * Draws one line with a shadow. {@code color} is 0xAARRGGBB; a color with alpha 0 (e.g. 0xFFFFFF)
     * is drawn opaque.
     */
    void text(String text, int x, int y, int color);

    /** Height of one line of text in GUI pixels. */
    int lineHeight();
}
