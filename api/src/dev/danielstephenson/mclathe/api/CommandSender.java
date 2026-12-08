package dev.danielstephenson.mclathe.api;

/** Whoever ran a command: a player, the console, a command block. */
public interface CommandSender {
    /** Display name ("Server" for the console). */
    String name();

    /** Sends a line of plain text back to the sender. */
    void reply(String message);

    /** The arguments this command was run with (empty for commands without arguments). */
    CommandArgs args();

    /** The game object (a command source), for version-bound mods. */
    Object handle();
}
