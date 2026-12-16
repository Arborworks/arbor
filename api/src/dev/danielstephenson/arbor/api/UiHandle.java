package dev.danielstephenson.arbor.api;

/**
 * A screen opened with {@link Client#openScreen(UiScreen)}: change it while it is open, or close it.
 *
 * @since 0.7.0
 */
public interface UiHandle {
    /** The live values of the screen's fields. */
    UiState state();

    /**
     * Swaps the tree for a new one (the screen's handlers stay; field values with the same id are kept).
     * Throws {@link IllegalArgumentException} when the new tree breaks the {@link UiLimits} or the id rules.
     */
    void replaceRoot(Node root);

    /** Closes the screen if it is still showing (returns to the screen below it). */
    void close();
}
