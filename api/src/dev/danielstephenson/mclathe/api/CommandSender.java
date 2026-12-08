package dev.danielstephenson.mclathe.api;

import java.util.Optional;

/** Whoever ran a command: a player, the console, a command block. */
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

    /** The game object (a command source), for version-bound mods. */
    Object handle();
}
