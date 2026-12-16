package dev.danielstephenson.arbor.api;

import java.util.function.Consumer;

/**
 * Describes one command with arguments and a permission level; {@link #executes} registers it.
 * <pre>
 *   commands.command("hello").optionalArgument("name", ArgType.WORD).executes(sender -> ...);
 *   commands.command("poke").permission(2).argument("target", ArgType.PLAYER).executes(...);
 * </pre>
 *
 * @since 0.1.0
 */
public interface CommandBuilder {
    /**
     * Who may run it, as the game's operator levels: 0 everyone (default), 1 moderators,
     * 2 game masters, 3 admins, 4 owners (the console has 4). Players below the level do not see
     * the command at all (it is left out of their command tree) and get "Unknown command".
     */
    CommandBuilder permission(int level);

    /**
     * Who may run it, by permission node: players with the node (see {@link Player#hasPermission(String)}), where
     * the node defaults to operator level {@code defaultLevel} (0-4) unless a {@link PermissionProvider} or
     * {@code config/arbor-permissions.properties} says otherwise. Players without it do not see the command and get
     * "Unknown command", as with {@link #permission(int)}; the console always may. Changes to the properties file are
     * picked up while the server runs, but a player's client keeps the command list it was sent until it rejoins.
     * Replaces any {@link #permission(int)} on the same command or subcommand.
     *
     * @since 0.7.0
     */
    default CommandBuilder permission(String node, int defaultLevel) {
        throw new UnsupportedOperationException("permission(String, int) needs Arbor 0.7.0 or later");
    }

    /** A required argument, in order. */
    CommandBuilder argument(String name, ArgType type);

    /** An optional argument; optional arguments come after all required ones. */
    CommandBuilder optionalArgument(String name, ArgType type);

    /**
     * A required argument that must be one of a fixed set of words, see {@link ArgType#choice}. Default method:
     * existing implementations still compile.
     */
    default CommandBuilder argument(String name, Choice choice) {
        throw new UnsupportedOperationException("argument(Choice)");
    }

    /** An optional {@link Choice} argument (after all required ones). */
    default CommandBuilder optionalArgument(String name, Choice choice) {
        throw new UnsupportedOperationException("optionalArgument(Choice)");
    }

    /**
     * Tab completion for the argument added last by {@link #argument(String, ArgType)} or
     * {@link #optionalArgument(String, ArgType)}: when a player presses tab on it, {@code provider} is asked for words
     * (for example players who joined before but are offline, or the mod's own names). Works for unmodified
     * vanilla clients (the client asks the server). It only suggests: any word the argument's type accepts still runs.
     * Not for {@link Choice} arguments or {@link ArgType#PLAYER}; a call with no argument before it, or twice on one
     * argument, ignores the whole command with a warning.
     * <pre>
     *   commands.command("mail").literal("send", c -> c.argument("to", ArgType.WORD)
     *       .suggests((sender, partial) -> knownNames).argument("text", ArgType.TEXT).executes(...)).register();
     * </pre>
     *
     * @since 0.8.0
     */
    default CommandBuilder suggests(SuggestionProvider provider) {
        throw new UnsupportedOperationException("suggests needs Arbor 0.8.0 or later");
    }

    /**
     * A literal subcommand: {@code /name literal ...}. {@code configure} gets a builder for the subcommand, which has
     * its own {@link #permission}, arguments, {@link #executes} (here it only sets the handler; the top-level command
     * is what registers) and further {@code literal}s, e.g. {@code /nations config set <key> <value>}. Each literal
     * shows in the client's tab completion as a real word. A command (or subcommand) has either arguments or
     * subcommands, not both; the command itself may still have a handler, which runs for the bare
     * {@code /name}. A subcommand's permission applies on top of its parent's (the stricter wins; players below it
     * do not see it). Mistakes (a second literal of the same name, a subcommand that does nothing) ignore the whole
     * command with a warning.
     * <pre>
     *   commands.command("pets")
     *       .literal("tame", c -> c.executes(sender -> ...))
     *       .literal("rename", c -> c.argument("name", ArgType.WORD).executes(...))
     *       .literal("admin", c -> c.permission(2).literal("reset", r -> r.executes(...)))
     *       .register();
     * </pre>
     */
    default CommandBuilder literal(String name, Consumer<CommandBuilder> configure) {
        throw new UnsupportedOperationException("literal");
    }

    /** Other names for this top-level command (Brigadier redirects), see {@link Commands#alias}. */
    default CommandBuilder alias(String... aliases) {
        throw new UnsupportedOperationException("alias");
    }

    /**
     * Registers a command that has no handler of its own, only subcommands: bare {@code /name} then reports the
     * game's usual "Incorrect argument". Top level only.
     */
    default void register() {
        throw new UnsupportedOperationException("register");
    }

    /** Registers the command. Read arguments with {@code sender.args()}. */
    void executes(CommandHandler handler);
}
