package dev.danielstephenson.arbor.api;

/** A chat message from a player. */
public interface ChatMessage {
    Player player();

    String text();
}
