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
     * (16 blocks, more when {@code volume} is above 1; a volume above 10 is lowered to 10, so the range is at most
     * 160 blocks). Throws IllegalArgumentException for an unknown sound id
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
     * particle id or dimension. Each call may send up to 1000 particles to every player in range and there is no
     * per-mod budget: a mod that calls this every tick with large counts can flood clients, so keep counts small
     * and calls infrequent.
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

    // ---- blocks, containers and item entities (needs Arbor 0.8.0 or later) ----

    /** True when the chunk holding the location is loaded in its dimension (never loads one). */
    default boolean isLoaded(Location location) {
        throw new UnsupportedOperationException("chunk checks need Arbor 0.8.0 or later");
    }

    /**
     * The full block state at the location as a vanilla state string, e.g.
     * {@code minecraft:crimson_button[face=floor,facing=north,powered=false]} (the game's own
     * {@code BlockStateParser} format, properties sorted). Empty for an unknown dimension or a chunk that is not
     * loaded; unlike {@link #blockAt} it never loads a chunk.
     */
    default Optional<String> blockState(Location location) {
        throw new UnsupportedOperationException("block states need Arbor 0.8.0 or later");
    }

    /**
     * Sets the block at the location to a vanilla state string (see {@link #blockState}; a bare id like
     * {@code minecraft:air} takes the block's default state). The game's usual block update and client sync
     * follow. With {@code onlyIfReplaceable} the old block must be air or replaceable (grass, snow layers, water)
     * and the new state must be able to survive there (a button needs a floor), as when a player places it;
     * otherwise nothing is changed. Returns false when nothing changed (unknown dimension or state, chunk not
     * loaded, refused). Saves stay vanilla data: the state is an ordinary block state.
     * <p>Without {@code onlyIfReplaceable} any block is replaced, a chest or bedrock included, and a container's
     * contents are lost: check {@link #blockState} first when the block may have changed since the mod placed it.
     * Call this, like the other world methods, on the server thread (a command, an event or a sync task), not from
     * an async task.
     */
    default boolean setBlockState(Location location, String state, boolean onlyIfReplaceable) {
        throw new UnsupportedOperationException("block states need Arbor 0.8.0 or later");
    }

    /**
     * Every loaded entity (players included) whose bounding box touches the box, in the dimension; empty for
     * an unknown dimension. The box is in block coordinates (doubles). Loaded chunks only, never loads one.
     */
    default List<EntityHandle> entitiesInBox(String dimension, double minX, double minY, double minZ,
                                             double maxX, double maxY, double maxZ) {
        throw new UnsupportedOperationException("entity box queries need Arbor 0.8.0 or later");
    }

    /**
     * True when the block at the location is a container the game's hoppers can use (chest, barrel, furnace,
     * shulker box, hopper, dropper...; a double chest counts as one container).
     */
    default boolean isContainer(Location location) {
        throw new UnsupportedOperationException("containers need Arbor 0.8.0 or later");
    }

    /**
     * Takes up to {@code count} items (1 to 64) of ONE stack from the container at {@code container} and drops
     * them as a new item entity at {@code dropAt} with no velocity; the stack keeps all its components. {@code face}
     * is the side of the container that is accessed ({@code up}, {@code down}, {@code north}...): a container with
     * slot rules (furnace, brewing stand, shulker box) only gives what the game's hoppers would take through that
     * face; {@code down} is what a hopper under it sees (a furnace gives its output). Empty when the chunk is not
     * loaded, the block is no container, or nothing can be taken. Nothing is lost: what leaves the container is the
     * item entity.
     */
    default Optional<EntityHandle> takeItem(Location container, String face, int count, Location dropAt) {
        throw new UnsupportedOperationException("containers need Arbor 0.8.0 or later");
    }

    /**
     * Moves up to {@code max} items of a dropped item entity into the container at {@code container}, through
     * {@code face} (the same rules as {@link #takeItem}, hopper rules for what each slot accepts: a furnace's
     * {@code up} face takes smeltable input, its sides take fuel only). Returns how many moved; the entity's stack
     * is shrunk by that many and the entity is removed when nothing is left. Items that do not fit stay in the
     * entity, so nothing is lost or duplicated.
     */
    default int insertItem(EntityHandle itemEntity, Location container, String face, int max) {
        throw new UnsupportedOperationException("containers need Arbor 0.8.0 or later");
    }
}
