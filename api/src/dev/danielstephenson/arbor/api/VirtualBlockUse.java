package dev.danielstephenson.arbor.api;

/**
 * A player right-clicks a virtual block, before the game does anything with it. {@link #cancel()} keeps the
 * stand-in's own behaviour (a button press, a crafter screen) from happening. Fires for both hands.
 *
 * @since 0.8.0
 */
public interface VirtualBlockUse extends BlockInteractEvent {
    /** The virtual block that was clicked. */
    VirtualBlock block();

    /** The record behind it. */
    VirtualBlockRecord record();
}
