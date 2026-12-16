package dev.danielstephenson.arbor.api;

import java.util.Map;

/**
 * The live values of a screen's widgets, by widget id. Reads and writes happen on the client thread.
 *
 * @since 0.7.0
 */
public interface UiState {
    /**
     * The current value of widget {@code id} as text: a text field's text, a slider's number ({@code 7}, {@code 2.5}),
     * {@code true}/{@code false} for a toggle, the chosen option of a cycle, the selected row id of a list (empty for none),
     * the selected tab's id of a tab bar.
     */
    String text(String id);

    /** The current text of the field {@code id} as a number (throws {@link NumberFormatException} when it is not one). */
    default double number(String id) {
        return Double.parseDouble(text(id).trim());
    }

    /** Sets the text of the text field {@code id}; the field on screen changes too (and its change handler runs). */
    void set(String id, String value);

    /** Every field's text by id, as a copy. */
    Map<String, String> snapshot();

    /**
     * A toggle's state. Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default boolean flag(String id) {
        throw new UnsupportedOperationException("UiState.flag needs Arbor 0.7.0 or later");
    }

    /**
     * The selected position of a cycle, list ({@code -1} for none) or tab bar. Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default int index(String id) {
        throw new UnsupportedOperationException("UiState.index needs Arbor 0.7.0 or later");
    }

    /**
     * Moves slider {@code id} to {@code value} (snapped to its step, clamped to its range); the change handler runs.
     * Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default void setNumber(String id, double value) {
        throw new UnsupportedOperationException("UiState.setNumber needs Arbor 0.7.0 or later");
    }

    /**
     * Sets toggle {@code id}; the change handler runs. Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default void setFlag(String id, boolean value) {
        throw new UnsupportedOperationException("UiState.setFlag needs Arbor 0.7.0 or later");
    }

    /**
     * Selects position {@code index} of cycle, list ({@code -1} clears the selection) or tab bar {@code id}; the
     * change handler runs. Needs Arbor 0.7.0 or later.
     *
     * @since 0.7.0
     */
    default void setIndex(String id, int index) {
        throw new UnsupportedOperationException("UiState.setIndex needs Arbor 0.7.0 or later");
    }
}
