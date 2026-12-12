package dev.danielstephenson.arbor.agent;

import java.util.function.Consumer;

/**
 * The per-frame primitive budget of one screen's canvases: {@link #take()} is true for the first {@code limit}
 * draw calls after {@link #newFrame()}, false after that, and one line is logged the first time a screen runs over.
 */
final class CanvasBudget {
    private final int limit;
    private final Consumer<String> log;
    private final String what;
    private int used;
    private boolean logged;

    CanvasBudget(int limit, String what, Consumer<String> log) {
        this.limit = limit;
        this.what = what;
        this.log = log;
    }

    /** Starts a frame: the count goes back to zero (the over-budget line is not logged again). */
    void newFrame() {
        used = 0;
    }

    /** Whether one more primitive may be drawn this frame. */
    boolean take() {
        if (used < limit) {
            used++;
            return true;
        }
        if (!logged) {
            logged = true;
            log.accept("canvas of " + what + " drew more than " + limit + " primitives in a frame; the rest are ignored");
        }
        return false;
    }

    int used() {
        return used;
    }
}
