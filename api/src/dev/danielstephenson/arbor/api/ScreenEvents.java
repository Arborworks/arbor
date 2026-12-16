package dev.danielstephenson.arbor.api;

import java.util.Map;

/**
 * What a player does on a server-driven screen (see {@link Player#openScreen}). Every method runs on the
 * server thread. The defaults do nothing, so a mod overrides only what it needs. Events are checked before
 * they get here: only ids that exist in the screen's tree arrive, values are at most
 * {@link UiLimits#MAX_FIELD_VALUE} characters, and a closed or unknown screen gets no events at all.
 *
 * @since 0.7.0
 */
public interface ScreenEvents {
    /** A button without text fields on the screen was pressed. */
    default void onClick(ScreenSession screen, String buttonId) {}

    /** A text field changed. Arbor's client does not send these in 0.7.0 (text goes with the next button press). */
    default void onChange(ScreenSession screen, String fieldId, String value) {}

    /** A button was pressed on a screen with text fields; {@code fields} holds every field's current text by id. */
    default void onSubmit(ScreenSession screen, String buttonId, Map<String, String> fields) {
        onClick(screen, buttonId);
    }

    /**
     * The screen ended without the mod calling {@link ScreenSession#close()}: the player pressed Escape or
     * another screen took over, the player left, or the mod opened a newer screen past the limit.
     */
    default void onClose(ScreenSession screen) {}
}
