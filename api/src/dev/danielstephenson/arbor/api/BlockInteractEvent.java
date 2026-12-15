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

    /**
     * {@code MAIN_HAND} or {@code OFF_HAND}.
     *
     * @deprecated use {@link #handType()}; removed in 1.0
     */
    @Deprecated(since = "0.8.0", forRemoval = true)
    String hand();

    /**
     * The hand used. The default maps {@link #hand()} with {@link Hand#parse}: {@code "OFF_HAND"} is {@link Hand#OFF_HAND}, any
     * other text (including null) is {@link Hand#MAIN_HAND}; it never throws. Arbor's own events implement it directly.
     *
     * @since 0.8.0
     */
    @SuppressWarnings("removal")
    default Hand handType() {
        return Hand.parse(hand());
    }

    /**
     * The same as {@link #handType()}: an earlier name from the 0.8.0 development builds, kept so mods built against
     * them still run.
     *
     * @deprecated use {@link #handType()}; removed in 1.0
     * @since 0.8.0
     */
    @Deprecated(since = "0.8.0", forRemoval = true)
    default Hand handSide() {
        return handType();
    }
}
