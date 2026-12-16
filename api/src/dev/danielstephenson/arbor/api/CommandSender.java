package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * Whoever ran a command: a player, the console, a command block.
 *
 * @since 0.1.0
 */
public interface CommandSender {
    /** Display name ("Server" for the console). */
    String name();

    /** Sends a line of plain text back to the sender. */
    void reply(String message);

    /** The arguments this command was run with (empty for commands without arguments). */
    CommandArgs args();

    /** The player who ran it, or empty for the console and command blocks. */
    Optional<Player> player();

    /** Whether the sender has at least this operator level (0-4); the console has all of them. */
    boolean hasPermission(int level);

    /**
     * A line of rich text back to the sender (the console gets the plain text).
     *
     * @since 0.7.0
     */
    default void reply(Text message) {
        throw new UnsupportedOperationException("reply(Text) needs Arbor 0.7.0 or later");
    }

    /**
     * Whether the sender has the permission node, see {@link Player#hasPermission(String, int)}; the console has every node.
     *
     * @since 0.7.0
     */
    default boolean hasPermission(String node, int defaultLevel) {
        throw new UnsupportedOperationException("hasPermission(String, int) needs Arbor 0.7.0 or later");
    }

    /** The game object (a command source), for version-bound mods. */
    Object handle();
}
