package dev.danielstephenson.arbor.api;

/**
 * A player used the item in a hand (right click in the air, or on a block the game lets the item
 * handle), before anything happens. {@link #cancel()} refuses the use: no effect, item untouched.
 */
public interface ItemUseEvent extends Cancellable {
    Player player();

    /** What the player holds in the hand that was used (empty stack: {@code count() == 0}). */
    ItemView item();

    /** {@code MAIN_HAND} or {@code OFF_HAND}. */
    String hand();
}
