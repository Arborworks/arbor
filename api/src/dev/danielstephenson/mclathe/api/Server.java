package dev.danielstephenson.mclathe.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A version-independent view of the running server. World methods must be called on the server
 * thread (events, commands, scheduler tasks). Before the server has started, {@link #players()}
 * is empty and {@link #handle()} is null.
 */
public interface Server {
    /** Ticks seen by the loader since start (counted by mc-lathe, not read from the game). */
    long tickCount();

    /** The players online now. */
    List<Player> players();

    Optional<Player> player(String name);

    Optional<Player> player(UUID uuid);

    /** A system line in every player's chat (and the server log). */
    void broadcast(String message);

    /** The block id at a location ("minecraft:stone", "minecraft:air"), or empty if the dimension is unknown. */
    Optional<String> blockAt(Location location);

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
