package dev.danielstephenson.arbor.api;

/**
 * One identity record: the block at the position is the virtual block {@code id}. {@code state} is the stand-in
 * state the world held when it was placed (vanilla state string); a record is only honoured while the world still
 * holds it.
 *
 * @since 0.8.0
 */
public record VirtualBlockRecord(String id, String dimension, int x, int y, int z, String state) {
    public BlockPos pos() {
        return new BlockPos(x, y, z);
    }

    /** The centre of the block. */
    public Location location() {
        return new Location(dimension, x + 0.5, y + 0.5, z + 0.5, 0f, 0f);
    }
}
