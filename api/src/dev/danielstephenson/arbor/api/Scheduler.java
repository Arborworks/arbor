package dev.danielstephenson.arbor.api;

/**
 * Runs code later on the server thread, counted in server ticks (20 per second when the server
 * keeps up). A task that throws is logged; a repeating one keeps its schedule. On the client
 * nothing runs. Tasks do not survive a restart.
 *
 * @since 0.1.0
 */
public interface Scheduler {
    /** Runs once, {@code delayTicks} ticks from now (0 = next tick). */
    Task runLater(long delayTicks, Runnable task);

    /** Runs every {@code periodTicks} ticks (at least 1), the first time {@code periodTicks} from now. */
    Task runEvery(long periodTicks, Runnable task);

    /** A scheduled task. */
    interface Task {
        /** Stops it; a task that is running now finishes. Safe to call more than once, or from inside the task. */
        void cancel();

        boolean isCancelled();
    }
}
