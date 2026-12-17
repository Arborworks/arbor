package dev.danielstephenson.arbor.api;

/**
 * Two animals in love are about to breed, before any baby exists. {@link #cancel()} stops the baby: nothing is
 * spawned and no experience drops. The food was already eaten, so both parents leave love mode (the game's own
 * {@code resetLove}) and do not retry until fed again; their breeding cooldown is not started. Fires once
 * per breeding, on the server thread. After a breeding that goes ahead, {@link EntityBreed} reports the baby.
 *
 * @since 0.9.0
 */
public interface EntityBreedEvent extends Cancellable {
    /** The animal that does the breeding (its goal started it). */
    EntityHandle parent();

    /** The other animal. */
    EntityHandle partner();
}
