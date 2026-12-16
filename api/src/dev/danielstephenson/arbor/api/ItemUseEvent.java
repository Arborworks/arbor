package dev.danielstephenson.arbor.api;

/**
 * A player used the item in a hand (right click in the air, or on a block the game lets the item
 * handle), before anything happens. {@link #cancel()} refuses the use: no effect, item untouched.
 */
public interface ItemUseEvent extends Cancellable {
    Player player();

    /** What the player holds in the hand that was used (empty stack: {@code count() == 0}). */
    ItemView item();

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
