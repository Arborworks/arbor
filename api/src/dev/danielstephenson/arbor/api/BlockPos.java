package dev.danielstephenson.arbor.api;

/**
 * A block position.
 *
 * @since 0.1.0
 */
public record BlockPos(int x, int y, int z) {
    /** The chunk of this block in the given dimension (floor division by 16, so negatives are right). */
    public ChunkPos chunk(String dimension) {
        return ChunkPos.ofBlock(dimension, x, z);
    }

    @Override
    public String toString() {
        return x + ", " + y + ", " + z;
    }
}
