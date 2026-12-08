package dev.danielstephenson.mclathe.api;

import java.util.UUID;

/**
 * A version-independent view of a player. Methods that touch the world (location, teleport,
 * messages) must be called on the server thread: in events, commands and scheduler tasks.
 */
public interface Player {
    String name();

    UUID uuid();

    /** Where the player is now. */
    Location location();

    /** Moves the player, across dimensions too. False if the dimension does not exist or the game refused. */
    boolean teleport(Location to);

    /** A line in the player's chat. */
    void sendMessage(String message);

    /** Text above the hotbar (the action bar). */
    void sendActionBar(String message);

    /** A title in the middle of the screen, with an optional subtitle (null or empty for none). */
    void sendTitle(String title, String subtitle);

    /** The player's operator level, 0 (everyone) to 4 (owner). */
    int permissionLevel();

    default boolean hasPermission(int level) {
        return permissionLevel() >= level;
    }

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
