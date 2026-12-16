package dev.danielstephenson.arbor.api;

/**
 * A box of blocks, both corners inclusive. The corners may be given in any order.
 *
 * @since 0.2.0
 */
public record Box(BlockPos min, BlockPos max) {
    public Box {
        BlockPos a = min;
        BlockPos b = max;
        min = new BlockPos(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()));
        max = new BlockPos(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
    }

    public static Box of(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Box(new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2));
    }

    public boolean contains(BlockPos p) {
        return p.x() >= min.x() && p.x() <= max.x() && p.y() >= min.y() && p.y() <= max.y()
                && p.z() >= min.z() && p.z() <= max.z();
    }
}
