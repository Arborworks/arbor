package dev.danielstephenson.arbor.api;

/**
 * A chunk (16 x 16 columns) in a dimension, e.g. {@code minecraft:overworld}.
 *
 * @since 0.5.0
 */
public record ChunkPos(String dimension, int x, int z) {
    /** The chunk that holds the block coordinates {@code blockX}, {@code blockZ} (floor division by 16). */
    public static ChunkPos ofBlock(String dimension, int blockX, int blockZ) {
        return new ChunkPos(dimension, Math.floorDiv(blockX, 16), Math.floorDiv(blockZ, 16));
    }

    @Override
    public String toString() {
        return dimension + " " + x + ", " + z;
    }
}
