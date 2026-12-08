package dev.danielstephenson.mclathe.api;

/** A block position. */
public record BlockPos(int x, int y, int z) {
    @Override
    public String toString() {
        return x + ", " + y + ", " + z;
    }
}
