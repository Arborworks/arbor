package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Optional;

/**
 * A model a vanilla client shows: several {@link ModelPart}s, each a block or item display entity sent as packets
 * only (nothing is added to the level or saved). The whole model can be moved and turned, and a part can be changed
 * while it is shown. With {@link #interpolation(int)} above 0 the client glides between the old and new state over
 * that many ticks (movement, turning, and a part's offset, scale and rotation), so an animation needs one change
 * per step, not one per frame. Call every method on the server thread. After {@link #remove()} every method but
 * {@link #removed()} throws IllegalStateException.
 *
 * @since 0.8.0
 */
public interface Model {
    /** Where the model's origin is; its yaw is the model's current turn. */
    Location location();

    /**
     * Moves the origin, and turns the model to the yaw of {@code to}. The parts glide there over {@link #interpolation}
     * ticks (at once when it is 0). A model stays in its dimension: another one throws IllegalArgumentException
     * (remove it and create a new one there), as does a number that is not finite.
     */
    Model moveTo(Location to);

    /** Turns the whole model about its origin to {@code yaw} degrees (game yaw: 0 faces south, 90 west). */
    Model rotate(float yaw);

    /** Ticks the client takes to glide to each change from now on, 0 (the start) to 1200; 0 means at once. */
    Model interpolation(int ticks);

    /** Replaces the part with this name, or adds it (up to {@link ModelSpec#MAX_PARTS}). Same block-or-item kind updates in place. */
    Model setPart(String name, ModelPart part);

    /** Takes a part away. Does nothing for an unknown name. */
    Model removePart(String name);

    Optional<ModelPart> part(String name);

    /** The part names in the order they were added. */
    List<String> partNames();

    /** Takes it away from every player and forgets it. Does nothing the second time. */
    void remove();

    /** True once {@link #remove} was called or the model was removed when the server stopped or its mod failed to load. */
    boolean removed();
}
