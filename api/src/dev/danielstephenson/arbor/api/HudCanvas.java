package dev.danielstephenson.arbor.api;

/**
 * Draws text and rectangles on the in-game HUD for one frame. Coordinates are GUI pixels (after the GUI
 * scale), from the top-left corner. Only valid inside the listener call. Colors are 0xAARRGGBB; a color
 * with alpha 0 (e.g. 0xFFFFFF) is drawn opaque, so use an alpha of 1 to 254 for a translucent one.
 */
public interface HudCanvas {
    /** Where something is anchored on the screen. */
    enum Anchor { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER }

    int width();

    int height();

    /** Draws one line with a shadow, at scale 1. */
    void text(String text, int x, int y, int color);

    /**
     * Draws one line; {@code x, y} is the top-left corner of the scaled text. {@code scale} multiplies the
     * text size (1 = normal, 2 = double), {@code shadow} draws the drop shadow.
     */
    void text(String text, int x, int y, int color, boolean shadow, float scale);

    /** Fills the rectangle at {@code x, y} of {@code width} by {@code height} GUI pixels. */
    void fill(int x, int y, int width, int height, int color);

    /** Width of a line of text in GUI pixels at scale 1. */
    int textWidth(String text);

    /** Height of one line of text in GUI pixels at scale 1. */
    int lineHeight();

    /**
     * The left edge for content {@code contentWidth} wide, anchored at {@code a}. The offset is a margin:
     * for the left/right anchors it moves the content away from that edge (toward the middle); for
     * {@link Anchor#CENTER} positive moves right.
     */
    default int anchorX(Anchor a, int offsetX, int contentWidth) {
        return switch (a) {
            case TOP_LEFT, BOTTOM_LEFT -> offsetX;
            case TOP_RIGHT, BOTTOM_RIGHT -> width() - contentWidth - offsetX;
            case CENTER -> (width() - contentWidth) / 2 + offsetX;
        };
    }

    /** The top edge for content {@code contentHeight} high; the offset moves it away from the top or bottom edge (CENTER: positive is down). */
    default int anchorY(Anchor a, int offsetY, int contentHeight) {
        return switch (a) {
            case TOP_LEFT, TOP_RIGHT -> offsetY;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> height() - contentHeight - offsetY;
            case CENTER -> (height() - contentHeight) / 2 + offsetY;
        };
    }

    /** One line of text placed by {@link #anchorX}/{@link #anchorY} using its scaled size. */
    default void anchoredText(String text, Anchor a, int offsetX, int offsetY, int color, boolean shadow, float scale) {
        int w = (int) Math.ceil(textWidth(text) * scale);
        int h = (int) Math.ceil(lineHeight() * scale);
        text(text, anchorX(a, offsetX, w), anchorY(a, offsetY, h), color, shadow, scale);
    }

    /**
     * One line of text on a filled background panel ({@code padding} GUI pixels around it), placed by anchor.
     * The panel, not the bare text, is what the anchor and offsets position.
     */
    default void anchoredLabel(String text, Anchor a, int offsetX, int offsetY, int color, boolean shadow,
                               float scale, int background, int padding) {
        int w = (int) Math.ceil(textWidth(text) * scale) + 2 * padding;
        int h = (int) Math.ceil(lineHeight() * scale) + 2 * padding;
        int x = anchorX(a, offsetX, w);
        int y = anchorY(a, offsetY, h);
        fill(x, y, w, h, background);
        text(text, x + padding, y + padding, color, shadow, scale);
    }
}
