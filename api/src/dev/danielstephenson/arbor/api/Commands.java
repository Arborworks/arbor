package dev.danielstephenson.arbor.api;

/**
 * Server command registration. Commands show up in the game's command tree (tab completion) and
 * survive {@code /reload}. Names: lowercase letters, digits, '-' and '_'; a name already registered
 * is ignored with a warning, as is a malformed command (e.g. an optional argument before a required one).
 * A command can have literal subcommands ({@link CommandBuilder#literal}) and aliases.
 *
 * @since 0.1.0
 */
public interface Commands {
    /** A plain {@code /name} with no arguments that everyone may run. */
    void register(String name, CommandHandler handler);

    /** Starts a command with arguments and/or a permission level; see {@link CommandBuilder}. */
    CommandBuilder command(String name);

    /**
     * A second name for the command {@code target} (a Brigadier redirect): {@code /alias rest} runs
     * {@code /target rest}, with the target's permission level, and shows in tab completion. The target may be
     * registered by any mod, before or after this call (aliases are resolved when the game builds its command
     * tree). An alias that is not a valid name, or is already a command or alias, is ignored with a warning, as
     * is one whose target does not exist. The same as {@link CommandBuilder#alias}.
     */
    default void alias(String alias, String target) {
        throw new UnsupportedOperationException("alias");
    }
}
