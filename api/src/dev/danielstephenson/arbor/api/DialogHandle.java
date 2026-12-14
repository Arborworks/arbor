package dev.danielstephenson.arbor.api;

/**
 * One shown dialog, returned by {@link Player#showDialog}. Server thread only.
 *
 * @since 0.8.0
 */
public interface DialogHandle {
    /** True until the player answered, the dialog was closed with {@link #close}, or the player left or it expired. */
    boolean isOpen();

    /** Takes the dialog off the player's screen (if it is still there) and forgets it; the answer callback never runs. */
    void close();
}
