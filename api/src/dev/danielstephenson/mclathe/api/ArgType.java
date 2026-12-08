package dev.danielstephenson.mclathe.api;

/** Command argument types (each is a type the game client already knows, so tab completion works). */
public enum ArgType {
    /** One word: letters, digits and {@code _-.+}. Read with {@link CommandArgs#string}. */
    WORD,
    /** The rest of the line, spaces included; must be the last argument. Read with {@link CommandArgs#string}. */
    TEXT,
    /** A whole number. Read with {@link CommandArgs#integer}. */
    INTEGER,
    /** One online player (a name or a selector such as {@code @p}). Read with {@link CommandArgs#player}. */
    PLAYER
}
