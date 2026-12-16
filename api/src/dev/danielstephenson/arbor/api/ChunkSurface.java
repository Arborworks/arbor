package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * A copy of the surface of one loaded chunk (16 x 16 columns), from {@link Server#chunkSurface}. Columns are indexed
 * {@code localZ * 16 + localX}; all arrays have 256 entries. A column's "top block" is the highest block the chosen
 * {@link Kind} counts; a column with none (an empty column) has {@code topY = minY - 1}, block id {@code minecraft:air} and
 * map colour 0.
 *
 * @param dimension  the dimension id, e.g. {@code minecraft:overworld}
 * @param chunkX     chunk x
 * @param chunkZ     chunk z
 * @param minY       the lowest block y of the dimension
 * @param topY       the y of each column's top block
 * @param blockIndex index into {@code palette} of each column's top block
 * @param palette    the distinct block ids of the top blocks, e.g. {@code minecraft:grass_block}
 * @param mapColor   the game's map colour id (0 to 63, vanilla {@code MapColor}) of each top block, as a filled map shows it
 * @since 0.8.0
 */
public record ChunkSurface(String dimension, int chunkX, int chunkZ, int minY, int[] topY, int[] blockIndex,
                           List<String> palette, int[] mapColor) {
    /** Which blocks count for the top: water and other fluids included, or only blocks that stop movement or are fluids. */
    public enum Kind {
        /** The game's {@code WORLD_SURFACE} heightmap: the highest non-air block (leaves, water and plants count). */
        WORLD_SURFACE,
        /** The game's {@code MOTION_BLOCKING} heightmap: the highest block that blocks motion or holds a fluid. */
        MOTION_BLOCKING
    }

    /** The block id of the top block of the column at local coordinates 0..15. */
    public String blockId(int localX, int localZ) {
        return palette.get(blockIndex[localZ * 16 + localX]);
    }

    /** The y of the top block of the column at local coordinates 0..15. */
    public int top(int localX, int localZ) {
        return topY[localZ * 16 + localX];
    }

    /** The map colour id of the top block of the column at local coordinates 0..15. */
    public int color(int localX, int localZ) {
        return mapColor[localZ * 16 + localX];
    }
}
