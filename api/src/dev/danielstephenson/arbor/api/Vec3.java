package dev.danielstephenson.arbor.api;

/**
 * A vector of three doubles: a velocity in blocks per tick (see {@link EntityHandle#velocity()}).
 *
 * @since 0.8.0
 */
public record Vec3(double x, double y, double z) {
    public static final Vec3 ZERO = new Vec3(0, 0, 0);
}
