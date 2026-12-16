package dev.danielstephenson.arbor.api;

/**
 * A chat message from a player.
 *
 * @since 0.1.0
 */
public interface ChatMessage {
    Player player();

    String text();
}
