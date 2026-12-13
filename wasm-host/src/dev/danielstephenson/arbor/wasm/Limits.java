package dev.danielstephenson.arbor.wasm;

/**
 * What one wasm call may use. {@code fuel} counts executed wasm instructions per call, {@code timeMillis} is the
 * wall-clock budget per call (host functions included), {@code maxMemoryPages} caps linear memory (64 KiB pages).
 * A call that goes over is stopped (an exception unwinds out of the interpreter) and counts as a strike.
 */
public record Limits(long fuel, long timeMillis, int maxMemoryPages, int maxStrikes) {
    public static final Limits DEFAULT = new Limits(20_000_000L, 2000L, 256, 3);

    public Limits {
        if (fuel < 1 || timeMillis < 1 || maxMemoryPages < 1 || maxStrikes < 1) {
            throw new IllegalArgumentException("limits must be positive");
        }
    }
}
