package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A version-independent view of the running server. World methods must be called on the server
 * thread (events, commands, scheduler tasks). Before the server has started, {@link #players()}
 * is empty and {@link #handle()} is null.
 */
public interface Server {
    /** Ticks seen by the loader since start (counted by arbor, not read from the game). */
    long tickCount();

    /** The players online now. */
    List<Player> players();

    Optional<Player> player(String name);

    Optional<Player> player(UUID uuid);

    /**
     * The id of a player who has joined this server before, found by name (case-insensitive) in the server's
     * user cache, online or not. Empty for a name the server has never seen. Does not ask Mojang.
     */
    Optional<UUID> playerId(String name);

    /** A system line in every player's chat (and the server log). */
    void broadcast(String message);

    /** Rich text to every player (and the console log as plain text). */
    default void broadcast(Text message) {
        throw new UnsupportedOperationException("broadcast(Text) needs Arbor 0.7.0 or later");
    }

    /** The block id at a location ("minecraft:stone", "minecraft:air"), or empty if the dimension is unknown. */
    Optional<String> blockAt(Location location);

    /**
     * The boss bar with this id (made on first use, then the same object). Vanilla clients show it.
     * Ids are shared by all mods: prefix yours (for example {@code "mymod:raid"}).
     */
    BossBar bossBar(String id);

    /** The live entity with this uuid in any dimension (loaded chunks only), or empty. */
    default Optional<EntityHandle> entity(UUID uuid) {
        return Optional.empty();
    }

    /**
     * Every loaded entity (players included) within {@code radius} blocks of the location, in the
     * location's dimension; empty for an unknown dimension.
     */
    default List<EntityHandle> entitiesNear(Location center, double radius) {
        return List.of();
    }

    /**
     * Spawns an entity of the given type id ({@code "minecraft:pig"}) at the location and returns
     * its handle; empty for an unknown type, a type that cannot be spawned, an unknown dimension
     * or a refused spawn.
     */
    default Optional<EntityHandle> spawn(String entityTypeId, Location at) {
        return Optional.empty();
    }

    /**
     * Plays a vanilla sound at the location to every player in that dimension who is close enough to hear it
     * (16 blocks, more when {@code volume} is above 1). Throws IllegalArgumentException for an unknown sound id
     * or dimension. Needs no client mod.
     *
     * @since 0.8.0
     */
    default void playSound(Location at, String soundId, float volume, float pitch) {
        throw new UnsupportedOperationException("Server.playSound needs Arbor 0.8.0 or later");
    }

    /**
     * Shows a vanilla particle to every player within 32 blocks of the location. See
     * {@link Player#spawnParticle} for the arguments and limits. Throws IllegalArgumentException for an unknown
     * particle id or dimension.
     *
     * @since 0.8.0
     */
    default void spawnParticle(Location at, String particleId, int count, double spread, double speed) {
        throw new UnsupportedOperationException("Server.spawnParticle needs Arbor 0.8.0 or later");
    }

    /** Name prefixes, suffixes and colours above heads and in the tab list; see {@link NameTags}. */
    default NameTags nameTags() {
        throw new UnsupportedOperationException("Server.nameTags needs Arbor 0.8.0 or later");
    }

    /** The scoreboard sidebar every player sees. */
    Sidebar sidebar();

    /** How many players are online now. */
    default int playersOnline() {
        return players().size();
    }

    /** Ticks per second, tick time, player counts and uptime (see {@link ServerStats}). */
    ServerStats stats();

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
