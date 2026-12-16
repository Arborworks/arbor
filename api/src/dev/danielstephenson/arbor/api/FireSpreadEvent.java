package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * Fire acts on a block. {@link #kind()} is {@code "ignite"} (fire is about to appear at {@link #pos()}, an
 * air block next to something flammable) or {@code "burn"} (the flammable block at {@link #pos()} is about to
 * be burnt away or replaced by fire). {@link #cancel()} leaves the block as it is; fire placed by a player or
 * lightning is not reported, only fire the game spreads on its own.
 *
 * @since 0.6.0
 */
public interface FireSpreadEvent extends Cancellable {
    String dimension();

    /** The block the fire would take over (ignite) or consume (burn). */
    BlockPos pos();

    /** The block id at {@link #pos()} now, e.g. {@code minecraft:oak_planks} or {@code minecraft:air}. */
    String blockId();

    /** {@code "ignite"} or {@code "burn"}. */
    String kind();

    /** The burning block that spreads (the fire block). */
    Optional<BlockPos> from();
}
