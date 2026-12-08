package dev.danielstephenson.mclathe.api;

/**
 * Describes one command with arguments and a permission level; {@link #executes} registers it.
 * <pre>
 *   commands.command("hello").optionalArgument("name", ArgType.WORD).executes(sender -> ...);
 *   commands.command("poke").permission(2).argument("target", ArgType.PLAYER).executes(...);
 * </pre>
 */
public interface CommandBuilder {
    /**
     * Who may run it, as the game's operator levels: 0 everyone (default), 1 moderators,
     * 2 game masters, 3 admins, 4 owners (the console has 4). Players below the level do not see
     * the command at all (it is left out of their command tree) and get "Unknown command".
     */
    CommandBuilder permission(int level);

    /** A required argument, in order. */
    CommandBuilder argument(String name, ArgType type);

    /** An optional argument; optional arguments come after all required ones. */
    CommandBuilder optionalArgument(String name, ArgType type);

    /** Registers the command. Read arguments with {@code sender.args()}. */
    void executes(CommandHandler handler);
}
