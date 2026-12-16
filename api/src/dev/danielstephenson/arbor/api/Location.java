package dev.danielstephenson.arbor.api;

/**
 * A position in a world: dimension id (e.g. "minecraft:overworld", "minecraft:the_nether"),
 * coordinates, and facing (yaw and pitch in degrees, as the game uses them).
 *
 * @since 0.1.0
 */
public record Location(String dimension, double x, double y, double z, float yaw, float pitch) {
    public static final String OVERWORLD = "minecraft:overworld";
    public static final String NETHER = "minecraft:the_nether";
    public static final String END = "minecraft:the_end";

    /** The block position this location is in. */
    public BlockPos blockPos() {
        return new BlockPos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    /** The chunk this location is in, in this location's dimension. */
    public ChunkPos chunk() {
        return ChunkPos.ofBlock(dimension, (int) Math.floor(x), (int) Math.floor(z));
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "%s %.1f, %.1f, %.1f (yaw %.0f, pitch %.0f)",
                dimension, x, y, z, yaw, pitch);
    }
}
