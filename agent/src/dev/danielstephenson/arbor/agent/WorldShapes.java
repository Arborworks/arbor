package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.WorldCanvas;

/** The pure argument rules of {@link WorldCanvas}: what a mod may pass, and how values are clamped. */
final class WorldShapes {
    private WorldShapes() {}

    /** Throws {@code IllegalArgumentException} for a NaN or infinite coordinate. */
    static void finite(double... coordinates) {
        for (double c : coordinates) {
            if (!Double.isFinite(c)) {
                throw new IllegalArgumentException("coordinate is not a finite number: " + c);
            }
        }
    }

    /** A colour with alpha 0 becomes opaque (the game's gizmos draw alpha 0 as invisible). */
    static int opaque(int argb) {
        return (argb >>> 24) == 0 ? argb | 0xFF000000 : argb;
    }

    /** Line width in pixels, 1 to 16 (NaN becomes 1). */
    static float width(float width) {
        return Float.isNaN(width) ? 1f : Math.max(1f, Math.min(16f, width));
    }

    /** Label scale, 0.25 to 4 (NaN becomes 1). */
    static float scale(float scale) {
        return Float.isNaN(scale) ? 1f : Math.max(0.25f, Math.min(4f, scale));
    }

    /** The label text cut to {@link WorldCanvas#MAX_LABEL} characters; null becomes empty. */
    static String label(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= WorldCanvas.MAX_LABEL ? text : text.substring(0, WorldCanvas.MAX_LABEL);
    }
}
