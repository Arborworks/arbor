package dev.danielstephenson.arbor.api;

import java.util.Map;

/** The live values of a screen's text fields, by widget id. Reads and writes happen on the client thread. */
public interface UiState {
    /** The current text of the field {@code id}. */
    String text(String id);

    /** The current text of the field {@code id} as a number (throws {@link NumberFormatException} when it is not one). */
    default double number(String id) {
        return Double.parseDouble(text(id).trim());
    }

    /** Sets the text of the field {@code id}; the field on screen changes too (and its change handler runs). */
    void set(String id, String value);

    /** Every field's text by id, as a copy. */
    Map<String, String> snapshot();
}
