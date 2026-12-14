package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Floating text for vanilla clients (see {@link Hologram}). Each hologram is shown to the players of its dimension
 * who are within {@link #SEE_BLOCKS} blocks and is sent again when a player joins, respawns, changes dimension or
 * walks into range. Nothing is added to the level and nothing is saved: a world loads the same with Arbor removed,
 * and holograms are in memory only, so make them again after a restart (a mod's {@code onLoad} or a join
 * listener is the usual place). The entity ids used come from the game's own counter, so they cannot collide
 * with a real entity. Holograms of a mod are removed when the server stops or the mod fails to load.
 * Each mod may have at most {@link #MAX_PER_MOD}. Call every method on the server thread.
 *
 * @since 0.8.0
 */
public interface Holograms {
    /** Players closer than this many blocks (in the hologram's dimension) see it. */
    int SEE_BLOCKS = 48;

    /** The most holograms one mod may have at a time; {@link #create} throws IllegalStateException beyond it. */
    int MAX_PER_MOD = 64;

    /**
     * Makes a hologram at {@code at}. Throws IllegalArgumentException for a null or empty text, a text longer than
     * 1000 characters, a coordinate that is not a finite number, or an unknown dimension; IllegalStateException
     * before the server has started or past {@link #MAX_PER_MOD}.
     */
    Hologram create(Location at, Text text);

    /** Plain-string form of {@link #create(Location, Text)}. */
    default Hologram create(Location at, String text) {
        return create(at, Text.literal(text));
    }

    /** The holograms this mod made and has not removed. */
    List<Hologram> list();
}
