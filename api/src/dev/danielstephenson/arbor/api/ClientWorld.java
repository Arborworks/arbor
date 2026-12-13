package dev.danielstephenson.arbor.api;

/**
 * A read-only view of the world the player is in, for client mods that draw maps or compasses. It shows only
 * what the player's own client already has loaded and what a paper map shows from above: the player's position
 * and the map color of the top block of a column. It has no underground, no cave, no block or entity lists and
 * no light levels, so it cannot be used to see through terrain. Unloaded chunks give no answer.
 *
 * <p>Get it from {@link Client#world()}; use it on the client thread (event listeners and key handlers run
 * there) and do not keep it between calls: it reads the live game each time.
 *
 * @since Arbor 0.7.0
 */
public interface ClientWorld {
    /** The farthest column, in blocks along x and along z from the player, that {@link #topColor} answers for. */
    int MAX_RANGE = 256;

    /** The player's x position. */
    double x();

    /** The player's feet y position. */
    double y();

    /** The player's z position. */
    double z();

    /** The direction the player faces, in degrees as the game counts them: 0 is south (+z), 90 west, 180 north, 270 east. */
    float yaw();

    /** The dimension id, e.g. {@code minecraft:overworld}. */
    String dimension();

    /**
     * The map color of the top block at the column {@code x, z} (block coordinates) as opaque {@code 0xFFRRGGBB},
     * the color a paper map would show (air and other see-through blocks are skipped; water is water). Returns 0
     * (alpha 0) for a column whose chunk is not loaded on this client, or farther than {@link #MAX_RANGE} blocks
     * from the player along either axis.
     */
    int topColor(int x, int z);

    /**
     * The y of the top block of the column {@code x, z} (the surface a paper map shows: the water surface over a
     * lake), for shading a map by slope. Same range and loaded-chunk rule as {@link #topColor}; returns
     * {@link Integer#MIN_VALUE} when it is not known (also on a loader that predates this method).
     */
    default int topHeight(int x, int z) {
        return Integer.MIN_VALUE;
    }
}
