package dev.danielstephenson.mclathe.api;

/**
 * An event a mod can refuse. Every listener runs (each can check {@link #isCancelled()}); if any
 * of them cancelled, the game treats the action the way it treats one it refuses itself.
 */
public interface Cancellable {
    void cancel();

    boolean isCancelled();
}
