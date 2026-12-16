package dev.danielstephenson.arbor.api;

/**
 * A texture whose pixels a mod replaces while it runs (a minimap, a chart, a game rendered off screen). Create one with
 * {@link Client#liveImage}, draw it in a canvas with {@link UiCanvas#liveImage}, feed it with {@link #update}. The
 * loader owns the game texture and uploads on the render thread; {@code update} may be called from any thread.
 * Sizes and rates are bounded by {@link LiveImageLimits}.
 *
 * @since 0.8.0
 */
public interface LiveImage extends AutoCloseable {
    /** The resource id to pass to {@link UiCanvas#texture} (it is {@code arbor:live/<name>}). */
    String textureId();

    int width();

    int height();

    /**
     * Replaces the pixels with {@code rgba}: exactly {@code width * height * 4} bytes, row by row from the top, each
     * pixel R, G, B, A. The array is copied. Returns false when the update was dropped by the rate limit (or the
     * image is closed); throws IllegalArgumentException for a wrong size.
     */
    boolean update(byte[] rgba);

    /** Releases the texture. Idempotent. */
    @Override
    void close();
}
