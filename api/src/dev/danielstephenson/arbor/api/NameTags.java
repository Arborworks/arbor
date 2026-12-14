package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * Text before and after a player's name and a name colour, shown above their head, in the tab list and in chat to
 * every player, vanilla clients included. Made of scoreboard-team packets sent to the players' connections only:
 * the server's scoreboard is never touched and nothing is saved with the world, so a world loads the same with
 * Arbor removed. Tags live in memory: set them again after a restart (a join listener is the usual place).
 * A player who is also on a real team of the server's own scoreboard may see that team win on some clients.
 * Call every method on the game (server) thread. A tag set for a player who is offline is remembered and sent
 * when they join; nothing is sent to other players meanwhile.
 *
 * @since 0.8.0
 */
public interface NameTags {
    /**
     * Sets the tag. {@code prefix} and {@code suffix} may be null or empty; {@code color} is one of the game's
     * sixteen chat colour names ({@code "red"}, {@code "dark_aqua"}, ...) or null for none. Throws
     * IllegalArgumentException for an unknown colour.
     */
    NameTags set(Player player, Text prefix, Text suffix, String color);

    /** Plain-string form of {@link #set(Player, Text, Text, String)}. */
    default NameTags set(Player player, String prefix, String suffix, String color) {
        return set(player, prefix == null ? null : Text.literal(prefix), suffix == null ? null : Text.literal(suffix), color);
    }

    /** Takes the tag off the player (everyone sees the plain name again). */
    void clear(Player player);

    /** The prefix and suffix text currently set for the player, as plain text (empty strings when none), if tagged. */
    Optional<String> describe(Player player);
}
