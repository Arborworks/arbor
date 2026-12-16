package dev.danielstephenson.arbor.api;

import java.util.Map;

/**
 * What a player answered in a {@link DialogSpec} dialog. Already checked by the agent: every value matches its
 * input (text within its length, toggles {@code "true"}/{@code "false"}, numbers within range, options one of the
 * declared ids) and the button is one of the spec's. Delivered once, on the server thread.
 *
 * @since 0.8.0
 */
public interface DialogAnswer {
    Player player();

    /** The id of the pressed button. */
    String button();

    /** Every input's answer as text, by key. */
    Map<String, String> values();

    /** The answer to a text or option input as text; an empty string when the key has no answer. */
    default String text(String key) {
        String v = values().get(key);
        return v == null ? "" : v;
    }

    /** The answer to a toggle input; false when the key has no answer. */
    default boolean flag(String key) {
        return "true".equals(values().get(key));
    }

    default double number(String key) {
        String v = values().get(key);
        return v == null ? 0 : Double.parseDouble(v);
    }
}
