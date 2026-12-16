package dev.danielstephenson.arbor.api;

/**
 * Draws text and rectangles on the in-game HUD for one frame. Coordinates are GUI pixels (after the GUI
 * scale), from the top-left corner. Only valid inside the listener call. Colors are 0xAARRGGBB; a color
 * with alpha 0 (e.g. 0xFFFFFF) is drawn opaque, so use an alpha of 1 to 254 for a translucent one.
 *
 * @since 0.1.0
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

    /** Most pixels along one side of an image (see {@link #image(int, int[], int, int, int, int, int)}). */
    int MAX_IMAGE_SIDE = 256;
    /** Most image slots one mod may use; slots are {@code 0} to this minus 1. */
    int MAX_IMAGE_SLOTS = 4;
    /** Largest {@code scale} of an image. */
    int MAX_IMAGE_SCALE = 8;

    /** {@link #image(int, int[], int, int, int, int, int)} in slot 0. */
    default void image(int[] argb, int width, int height, int x, int y, int scale) {
        image(0, argb, width, height, x, y, scale);
    }

    /**
     * Draws a picture from pixels: {@code argb} holds {@code width * height} colors {@code 0xAARRGGBB} row by row
     * (the alpha is used as given: 0 is see-through), drawn with its top-left corner at {@code x, y} GUI pixels, each
     * picture pixel {@code scale} GUI pixels wide and high (nearest neighbour, no smoothing). Sizes are limited to
     * {@link #MAX_IMAGE_SIDE} per side and {@link #MAX_IMAGE_SCALE} for the scale.
     *
     * <p>Each mod has {@link #MAX_IMAGE_SLOTS} slots, each backed by one texture that Arbor creates, keeps and
     * reuses; the pixels are uploaded to the graphics card only when they differ from the last call for that slot,
     * so drawing the same array every frame is cheap. Keep one slot for one picture. The array is copied; change
     * it as you like afterwards.
     *
     * @throws IllegalArgumentException for a null or too short array, a size or scale out of range, or a bad slot
     * @throws UnsupportedOperationException on a loader older than Arbor 0.7.0
     * @since 0.7.0
     */
    default void image(int slot, int[] argb, int width, int height, int x, int y, int scale) {
        throw new UnsupportedOperationException("HudCanvas.image needs Arbor 0.7.0 or later");
    }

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
