package dev.danielstephenson.arbor.api;

/**
 * A player acting on a block.
 *
 * @since 0.1.0
 */
public interface BlockEvent {
    Player player();

    BlockPos pos();

    /** The dimension of the block (and of the player), e.g. {@code minecraft:overworld}. */
    String dimension();

    /** The chunk of the block. */
    default ChunkPos chunk() {
        return pos().chunk(dimension());
    }
}
