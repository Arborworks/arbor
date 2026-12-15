package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Optional;

/**
 * An explosion (TNT, creeper, bed, crystal, wither, fireball) is about to change the world: {@link #blocks()}
 * are the blocks it would destroy (and, for a fiery one, set alight). Remove entries to spare single blocks;
 * {@link #cancel()} spares all of them and no fire starts. Entities caught in the blast are still hurt; guard
 * those with the damage event.
 *
 * @since 0.6.0
 */
public interface ExplosionEvent extends Cancellable {
    /** The dimension id, e.g. {@code minecraft:overworld}. */
    String dimension();

    /** Where the blast is centered. */
    Location center();

    /** The blast radius. */
    float radius();

    /** The entity that caused it (the primed TNT, the creeper, the fireball ...); empty for a bed or anchor. */
    Optional<EntityHandle> source();

    /** The blocks to be destroyed: a live list, removing an element spares that block. Adding is not supported. */
    List<BlockPos> blocks();
}
