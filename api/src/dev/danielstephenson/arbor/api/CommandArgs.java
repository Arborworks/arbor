package dev.danielstephenson.arbor.api;

/**
 * The arguments a command was run with, by name. Reading a missing or wrongly typed one throws.
 *
 * @since 0.1.0
 */
public interface CommandArgs {
    /** True if the argument was given (always true for required ones). */
    boolean has(String name);

    /** The argument as text. Throws IllegalArgumentException when no argument of that name was given. */
    String string(String name);

    /** The argument as an int. Throws IllegalArgumentException when no argument of that name was given. */
    int integer(String name);

    /** The argument as a player (an argument declared with the player type). Throws IllegalArgumentException when no argument of that name was given. */
    Player player(String name);
}
