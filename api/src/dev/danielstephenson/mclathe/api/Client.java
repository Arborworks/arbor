package dev.danielstephenson.mclathe.api;

/** A version-independent view of the running game client. */
public interface Client {
    /** Client ticks seen by the loader since start (counted by mc-lathe). */
    long tickCount();

    /** The game object the hook saw (the client, or the title screen), for version-bound mods. */
    Object handle();
}
