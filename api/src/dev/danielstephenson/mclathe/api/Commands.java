package dev.danielstephenson.mclathe.api;

/**
 * Server command registration. Commands show up in the game's command tree (tab completion) and
 * survive {@code /reload}. Names: lowercase letters, digits, '-' and '_'; a name already registered
 * is ignored with a warning, as is a malformed command (e.g. an optional argument before a required one).
 */
public interface Commands {
    /** A plain {@code /name} with no arguments that everyone may run. */
    void register(String name, CommandHandler handler);

    /** Starts a command with arguments and/or a permission level; see {@link CommandBuilder}. */
    CommandBuilder command(String name);
}
