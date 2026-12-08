package dev.danielstephenson.mclathe.api;

/** A version-independent view of the running server. */
public interface Server {
    /** Ticks seen by the loader since start (counted by mc-lathe, not read from the game). */
    long tickCount();

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
