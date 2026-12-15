package dev.danielstephenson.arbor.api;

/**
 * A player right-clicks a block, before the game does anything with it: no block use (door, chest,
 * lever, button), no item use on the block, no placement. {@link #cancel()} makes the game answer
 * "nothing happened": the block and the item stay as they were and the client's guess is undone.
 * Fires for both hands (an empty hand too), so one click can arrive twice.
 */
public interface BlockInteractEvent extends Cancellable {
    Player player();

    /** The block id at the clicked position ({@code minecraft:oak_door}). */
    String blockId();

    /** The clicked block. */
    BlockPos pos();

    /** The dimension id, e.g. {@code minecraft:overworld}. */
    String dimension();

    /** {@code MAIN_HAND} or {@code OFF_HAND}. */
    String hand();

    /** The hand as an enum (Arbor 0.8.0 or later calls it; the default parses {@link #hand()}). */
    default Hand handSide() {
        return Hand.parse(hand());
    }
}
