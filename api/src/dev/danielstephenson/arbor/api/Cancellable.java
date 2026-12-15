package dev.danielstephenson.arbor.api;

/**
 * An event a mod can refuse. Every listener runs (each can check {@link #isCancelled()}); if any
 * of them cancelled, the game treats the action the way it treats one it refuses itself.
 *
 * @since 0.1.0
 */
public interface Cancellable {
    /** Refuses the action. Cancelling twice is harmless; a cancelled event stays cancelled for the listeners after this one. */
    void cancel();

    /** True once any listener (this one or an earlier one) has called {@link #cancel}. */
    boolean isCancelled();
}
