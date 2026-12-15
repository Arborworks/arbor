package dev.danielstephenson.arbor.api;

/**
 * Hard limits of {@link LiveImage}s, and the pure checks the loader applies (no game needed).
 *
 * @since 0.8.0
 */
public final class LiveImageLimits {
    private LiveImageLimits() {}

    /** Largest side of a live image, in pixels. */
    public static final int MAX_SIDE = 512;
    /** Most live images open at once (all mods together on one client). */
    public static final int MAX_OPEN = 8;
    /** Most accepted updates per second of one image; faster ones are dropped. */
    public static final int MAX_UPDATES_PER_SECOND = 30;
    /** What a live image name looks like. */
    public static final String NAME_PATTERN = "[a-z0-9_.-]{1,64}";

    /** Throws IllegalArgumentException when the name or size is not allowed, or {@code open} images are already open. */
    public static void check(String name, int width, int height, int open) {
        if (name == null || !name.matches(NAME_PATTERN)) {
            throw new IllegalArgumentException("live image name must match " + NAME_PATTERN + ": " + name);
        }
        if (width < 1 || width > MAX_SIDE || height < 1 || height > MAX_SIDE) {
            throw new IllegalArgumentException("live image size must be 1.." + MAX_SIDE + ": " + width + "x" + height);
        }
        if (open >= MAX_OPEN) {
            throw new IllegalArgumentException("at most " + MAX_OPEN + " live images may be open");
        }
    }

    /** Throws IllegalArgumentException unless {@code rgba} holds exactly {@code width * height} pixels of 4 bytes. */
    public static void checkPixels(int width, int height, int byteCount) {
        if (byteCount != width * height * 4) {
            throw new IllegalArgumentException("expected " + width * height * 4 + " RGBA bytes, got " + byteCount);
        }
    }

    /** Admits at most {@link #MAX_UPDATES_PER_SECOND} updates per second (evenly spaced), thread safe. */
    public static final class RateLimiter {
        private static final long INTERVAL = 1_000_000_000L / MAX_UPDATES_PER_SECOND;
        private long next = Long.MIN_VALUE;
        private boolean started;

        /** True when an update at time {@code nowNanos} (monotonic) is accepted; false when it should be dropped. */
        public synchronized boolean tryAcquire(long nowNanos) {
            if (started && nowNanos - next < 0) {
                return false;
            }
            started = true;
            next = nowNanos + INTERVAL - INTERVAL / 20; // 5% slack so a steady 30 fps producer is never dropped
            return true;
        }
    }
}
