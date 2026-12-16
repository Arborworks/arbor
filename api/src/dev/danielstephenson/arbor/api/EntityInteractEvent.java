package dev.danielstephenson.arbor.api;

/**
 * A player right-clicks an entity, before the entity or the held item reacts. {@link #cancel()} makes the
 * game answer "nothing happened": the entity and the item stay as they were (no milking, shearing, saddling,
 * taming food, trading or item-frame rotation). A click that ends up as an attack is another packet and not
 * reported here. Fires per hand, so one click can arrive twice.
 */
public interface EntityInteractEvent extends Cancellable {
    Player player();

    /** The clicked entity (live: it can be renamed, tagged and so on). */
    EntityHandle target();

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

    /** What the player holds in the hand used for the click (empty stack: {@code count() == 0}). */
    ItemView item();
}
