package dev.danielstephenson.arbor.agent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Where a mod's exceptions end up: one log line per (mod, where) the first time, then again only at
 * the 10th, 100th, 1000th ... failure with the count, so a listener that throws on every tick cannot
 * flood the console. Never rethrows: the game and the other mods carry on.
 */
final class ModFailures {
    private static final Map<String, AtomicLong> COUNTS = new ConcurrentHashMap<>();

    private static volatile java.util.function.Consumer<String> failedListener = m -> { };

    private ModFailures() {}

    /** Told (from any thread) the id of a mod each time a failure is logged, e.g. to release its textures. */
    static void onFailed(java.util.function.Consumer<String> listener) {
        failedListener = listener == null ? m -> { } : listener;
    }

    static void report(String modId, String where, Throwable t) {
        long n = COUNTS.computeIfAbsent(modId + "\u0000" + where, k -> new AtomicLong()).incrementAndGet();
        if (n == 1) {
            ModLoader.log("mod " + modId + " failed in " + where + ": " + t);
            failedListener.accept(modId);
        } else if (isPowerOfTen(n)) {
            ModLoader.log("mod " + modId + " failed in " + where + " again (" + n + " times so far): " + t);
            failedListener.accept(modId);
        }
    }

    /** How often (mod, where) failed so far; for tests. */
    static long count(String modId, String where) {
        AtomicLong n = COUNTS.get(modId + "\u0000" + where);
        return n == null ? 0 : n.get();
    }

    private static boolean isPowerOfTen(long n) {
        while (n >= 10 && n % 10 == 0) {
            n /= 10;
        }
        return n == 1;
    }
}
