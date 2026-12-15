package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Multi-part models for vanilla clients (see {@link Model}): groups of block and item display entities that exist
 * only as packets, so nothing is added to the level or saved. Each model is shown to the players of its dimension
 * who are within {@link #SEE_BLOCKS} blocks and is sent again when a player joins, respawns, changes dimension or
 * walks into range. Models are in memory only: make them again after a restart. The entity ids come from the
 * game's own counter, so they cannot collide with a real entity. A mod's models are removed when the server stops
 * or the mod fails to load. Each mod may have at most {@link #MAX_PER_MOD} models. Call every method on the server thread.
 *
 * @since 0.8.0
 */
public interface Models {
    /** Players closer than this many blocks (in the model's dimension) see it. */
    int SEE_BLOCKS = 64;

    /** The most models one mod may have at a time; {@link #create} throws IllegalStateException beyond it. */
    int MAX_PER_MOD = 16;

    /**
     * Makes a model whose origin is {@code at} (its yaw turns the whole model). Throws IllegalArgumentException for a
     * null spec, a coordinate that is not a finite number, an unknown dimension, or a part naming a block state or
     * item the game does not know; IllegalStateException before the server has started or past {@link #MAX_PER_MOD}.
     */
    Model create(Location at, ModelSpec spec);

    /** The models this mod made and has not removed. */
    List<Model> list();
}
