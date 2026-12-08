package dev.danielstephenson.mclathe.api;

/** The arguments a command was run with, by name. Reading a missing or wrongly typed one throws. */
public interface CommandArgs {
    /** True if the argument was given (always true for required ones). */
    boolean has(String name);

    String string(String name);

    int integer(String name);

    Player player(String name);
}
