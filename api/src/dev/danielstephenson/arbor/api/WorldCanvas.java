package dev.danielstephenson.arbor.api;

/**
 * Simple shapes drawn in the 3D world, once per frame, from a {@link ClientEvents#onWorldDraw} listener. Drawing is
 * immediate-mode: nothing is retained, so a listener calls the same methods every frame and shapes that are no longer
 * drawn are gone the next frame. Shapes are depth-tested (hidden behind blocks) unless {@link #seeThrough} is on.
 *
 * <p>Coordinates are world coordinates. Colours are {@code 0xAARRGGBB}; a colour with alpha 0 is drawn opaque, the
 * way the game's own debug shapes treat it. At most {@link #MAX_SHAPES} shapes a frame per mod are drawn, the rest are
 * ignored with one log line. A server can turn world drawing off with the feature policy {@link #POLICY_KEY}
 * ({@code "off"}, see {@link Client#serverPolicy}): the listener is then not called at all. A mod that draws something
 * the player relies on should check that policy and say so when it is off. A canvas is valid only inside the
 * callback that received it: calls made on a kept reference after the callback returned are ignored.
 *
 * @since 0.8.0
 */
public interface WorldCanvas {
    /** The feature-policy key a server sets to {@code "off"} to disable world drawing. */
    String POLICY_KEY = "worlddraw";

    /** The most shapes one mod draws in a frame. */
    int MAX_SHAPES = 512;

    /** The longest label, in characters; longer text is cut. */
    int MAX_LABEL = 64;

    /** Whether the shapes drawn after this call show through blocks (default off). */
    void seeThrough(boolean seeThrough);

    /** The outline of one block's cube. */
    void blockOutline(int x, int y, int z, int color);

    /** The outline of the box between two corners (any order). */
    void box(double x1, double y1, double z1, double x2, double y2, double z2, int color);

    /** A translucent solid box between two corners; use an alpha below 255 to see inside. */
    void filledBox(double x1, double y1, double z1, double x2, double y2, double z2, int color);

    /** A line between two points, {@code width} in pixels (1 to 16). */
    void line(double x1, double y1, double z1, double x2, double y2, double z2, int color, float width);

    /** Text that always faces the camera, centred on the point; {@code scale} 1 is the game's default size. */
    void label(String text, double x, double y, double z, int color, float scale);
}
