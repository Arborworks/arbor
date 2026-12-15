package dev.danielstephenson.arbor.api;

/**
 * One server-driven screen of one player, returned by {@link Player#openScreen}. Server thread only.
 *
 * @since 0.7.0
 */
public interface ScreenSession {
    /** How the screen stands. Everything except OPEN is final. */
    enum Status {
        /** Shown (or on its way to the player's screen). */
        OPEN,
        /** Ended: closed by the mod, the player, or a newer screen. */
        CLOSED,
        /** The player does not run Arbor, so nothing was sent. */
        NO_ARBOR,
        /** The player's Arbor is too old for server screens, so nothing was sent. */
        NO_UI_SUPPORT,
        /** The tree cannot be sent (too large for the wire). */
        REFUSED,
        /** The player has been sent too many screen messages lately; try again later. */
        RATE_LIMITED
    }

    /** The player the screen belongs to. */
    Player player();

    /** How the screen stands now; see {@link Status}. Everything except OPEN is final. */
    Status status();

    /** True while {@link #status()} is OPEN. */
    default boolean isOpen() {
        return status() == Status.OPEN;
    }

    /**
     * Sets the text of the text field {@code fieldId} on the player's screen. False if the screen is not open
     * or the message could not be sent. Throws IllegalArgumentException for an id that is not a text field of
     * the current tree.
     */
    boolean setText(String fieldId, String text);

    /**
     * Swaps the whole tree (and the handlers stay this session's). Labels have no id, so this is how a label
     * changes. False if the screen is not open or the tree could not be sent.
     */
    boolean replace(UiScreen screen);

    /** Closes the screen on the player's side. {@link ScreenEvents#onClose} is not called for this. */
    void close();
}
