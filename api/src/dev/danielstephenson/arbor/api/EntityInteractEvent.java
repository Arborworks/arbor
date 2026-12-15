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

    /** {@code MAIN_HAND} or {@code OFF_HAND}. */
    String hand();

    /** The hand as an enum (Arbor 0.8.0 or later calls it; the default parses {@link #hand()}). */
    default Hand handSide() {
        return Hand.parse(hand());
    }

    /** What the player holds in the hand used for the click (empty stack: {@code count() == 0}). */
    ItemView item();
}
