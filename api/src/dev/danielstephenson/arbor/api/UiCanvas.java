package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws shapes, text, textures and items inside a {@link Ui#canvas canvas} node (or over a whole UI screen, see
 * {@link ClientEvents#onScreenDraw}) for one frame. Coordinates are GUI pixels (after the GUI scale) from the
 * canvas's top-left corner; only valid inside the painter call. Colors are 0xAARRGGBB; a color with alpha 0 (e.g.
 * 0xFFFFFF) is drawn opaque, so use an alpha of 1 to 254 for a translucent one. No game objects are exposed.
 *
 * <p>Every draw call counts as one primitive; after {@link #MAX_PRIMITIVES} in one frame the rest are ignored (the
 * loader logs one line per screen). The painter runs on the render thread every frame, so keep it cheap.
 *
 * @since 0.7.0
 */
public interface UiCanvas {
    /** Most draw calls per frame (all canvases of the screen together); later ones are ignored. */
    int MAX_PRIMITIVES = 2000;

    /** Deepest {@link #push} nesting; a deeper push throws IllegalStateException (the painter is stopped and unwound). */
    int MAX_POSE_DEPTH = 12;

    /** Deepest {@link #pushClip} nesting; a deeper one throws IllegalStateException. */
    int MAX_CLIP_DEPTH = 8;

    /** Largest single scale factor of {@link #scale} (the smallest is its inverse); the product over nested levels is limited to {@link #MAX_TOTAL_SCALE}. */
    float MAX_SCALE = 16f;

    /** Largest total scale (and, inverted, smallest) of all nested {@link #scale} calls. */
    float MAX_TOTAL_SCALE = 64f;

    /** Width of this canvas in GUI pixels (for a screen-wide canvas: the screen). */
    int width();

    /** Height of this canvas in GUI pixels. */
    int height();

    /** Width of a line of text in GUI pixels at scale 1. */
    int textWidth(String text);

    /** Height of one line of text in GUI pixels at scale 1. */
    int lineHeight();

    /** Fills the rectangle at {@code x, y} of {@code width} by {@code height}. */
    void fill(int x, int y, int width, int height, int color);

    /** Fills a rectangle with a vertical gradient from {@code topColor} to {@code bottomColor}. */
    void fillGradient(int x, int y, int width, int height, int topColor, int bottomColor);

    /** Draws a 1 pixel border inside the rectangle. */
    void outline(int x, int y, int width, int height, int color);

    /**
     * Draws one line; {@code x, y} is the top-left corner of the scaled text. {@code scale} multiplies the text
     * size (above 0, at most 16), {@code shadow} draws the drop shadow.
     */
    void text(String text, int x, int y, int color, boolean shadow, float scale);

    /**
     * Draws a region of a texture. {@code id} is a resource id such as {@code minecraft:textures/block/stone.png}
     * (the game's resources, resource packs, or a mod's jar assets), the texture is {@code textureWidth} by
     * {@code textureHeight} pixels, and the region at {@code u, v} of {@code regionWidth} by {@code regionHeight}
     * is stretched onto {@code width} by {@code height} at {@code x, y}. An unknown id draws the game's missing-texture
     * pattern. The textured pipeline is chosen by the loader (26.3: {@code RenderPipelines.GUI_TEXTURED}).
     */
    void texture(String id, int x, int y, int width, int height, float u, float v, int regionWidth, int regionHeight,
                 int textureWidth, int textureHeight);

    /** Draws the item with registry id {@code itemId} (e.g. {@code minecraft:diamond}) as a 16 by 16 GUI icon. An unknown id is skipped. */
    void item(String itemId, int x, int y);

    /** Draws an item icon {@code scale} times its 16 by 16 size with its top-left corner at {@code x, y} (see {@link #scale} for the limits). */
    default void item(String itemId, int x, int y, float scale) {
        push();
        try {
            translate(x, y);
            scale(scale, scale);
            item(itemId, 0, 0);
        } finally {
            pop();
        }
    }

    /** Like the long form for a texture of {@code width} by {@code height}: the region at {@code u, v} is drawn unscaled (texture size 256 by 256). */
    default void texture(String id, int x, int y, int width, int height, float u, float v) {
        texture(id, x, y, width, height, u, v, width, height, 256, 256);
    }

    /** One line with a shadow at scale 1. */
    default void text(String text, int x, int y, int color) {
        text(text, x, y, color, true, 1f);
    }

    /** Splits {@code text} (spaces and {@code \n}) into lines no wider than {@code maxWidth} at scale 1; a single longer word keeps its own line. */
    default List<String> wrap(String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ")) {
                String next = line.length() == 0 ? word : line + " " + word;
                if (line.length() > 0 && textWidth(next) > maxWidth) {
                    lines.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(next);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

    /** Draws word-wrapped text from {@code x, y} and returns the height used in GUI pixels. */
    default int textWrapped(String text, int x, int y, int maxWidth, int color, boolean shadow) {
        int h = 0;
        for (String line : wrap(text, maxWidth)) {
            text(line, x, y + h, color, shadow, 1f);
            h += lineHeight() + 1;
        }
        return h;
    }

    /**
     * Saves the pose (translate, scale and rotate state); the matching {@link #pop} restores it. At most
     * {@link #MAX_POSE_DEPTH} levels. Pushes left open when the painter returns are popped by the loader with one log line;
     * a {@link #pop} without a push is ignored with one log line.
     *
     * @since 0.7.0
     */
    default void push() {
        throw new UnsupportedOperationException("canvas pose needs Arbor 0.7.0 or later");
    }

    /**
     * Restores the pose saved by the last {@link #push}.
     *
     * @since 0.7.0
     */
    default void pop() {
        throw new UnsupportedOperationException("canvas pose needs Arbor 0.7.0 or later");
    }

    /**
     * Moves the origin by {@code dx, dy} GUI pixels (finite, at most 100000 either way) for the draws after it.
     *
     * @since 0.7.0
     */
    default void translate(float dx, float dy) {
        throw new UnsupportedOperationException("canvas pose needs Arbor 0.7.0 or later");
    }

    /**
     * Multiplies the size of later draws by {@code sx, sy} around the origin; each factor is in
     * {@code 1/MAX_SCALE .. MAX_SCALE} and the product of all nested levels stays within {@code 1/MAX_TOTAL_SCALE ..
     * MAX_TOTAL_SCALE}, otherwise an IllegalArgumentException is thrown.
     *
     * @since 0.7.0
     */
    default void scale(float sx, float sy) {
        throw new UnsupportedOperationException("canvas pose needs Arbor 0.7.0 or later");
    }

    /**
     * Rotates later draws clockwise by {@code degrees} around the origin (translate first to pick the pivot).
     *
     * @since 0.7.0
     */
    default void rotate(float degrees) {
        throw new UnsupportedOperationException("canvas pose needs Arbor 0.7.0 or later");
    }

    /**
     * Limits later draws to the rectangle (in the current pose, so an axis-aligned bounding box when rotated), inside
     * every clip pushed before it and inside the canvas itself. At most {@link #MAX_CLIP_DEPTH} levels; the matching
     * {@link #popClip} removes it. Clips left open when the painter returns are removed by the loader with one log line.
     *
     * @since 0.7.0
     */
    default void pushClip(int x, int y, int width, int height) {
        throw new UnsupportedOperationException("canvas clip needs Arbor 0.7.0 or later");
    }

    /**
     * Removes the last {@link #pushClip}; without one it is ignored with one log line.
     *
     * @since 0.7.0
     */
    default void popClip() {
        throw new UnsupportedOperationException("canvas clip needs Arbor 0.7.0 or later");
    }

    /**
     * Draws the local player's model (as the inventory screen does) filling the rectangle at {@code x, y}, with
     * {@code scale} GUI pixels per block (about 30 for a 50 by 80 rectangle); the model turns to face
     * {@code lookX, lookY} (canvas coordinates). Does nothing outside a world.
     *
     * @since 0.7.0
     */
    default void player(int x, int y, int width, int height, int scale, float lookX, float lookY) {
        throw new UnsupportedOperationException("canvas player needs Arbor 0.7.0 or later");
    }

    /** Draws the whole {@code image} stretched onto {@code width} by {@code height} at {@code x, y}. */
    default void liveImage(LiveImage image, int x, int y, int width, int height) {
        texture(image.textureId(), x, y, width, height, 0, 0, image.width(), image.height(), image.width(), image.height());
    }
}
