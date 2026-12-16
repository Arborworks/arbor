package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * Command argument types (each is a type the game client already knows, so tab completion works).
 *
 * @since 0.1.0
 */
public enum ArgType {
    /** One word: letters, digits and {@code _-.+}. Read with {@link CommandArgs#string}. */
    WORD,
    /** The rest of the line, spaces included; must be the last argument. Read with {@link CommandArgs#string}. */
    TEXT,
    /** A whole number. Read with {@link CommandArgs#integer}. */
    INTEGER,
    /** One online player (a name or a selector such as {@code @p}). Read with {@link CommandArgs#player}. */
    PLAYER;

    /**
     * An argument that must be one of {@code values} (each: lowercase letters, digits, {@code _-.+}), for
     * {@link CommandBuilder#argument(String, Choice)}. This is a static method on the enum, not a constant, so
     * the enum's constants, ordinals and {@code switch} statements in existing mods are unchanged. Read with
     * {@link CommandArgs#string}.
     */
    public static Choice choice(String... values) {
        return new Choice(List.of(values));
    }
}
