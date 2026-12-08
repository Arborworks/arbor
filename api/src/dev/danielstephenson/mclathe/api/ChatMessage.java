package dev.danielstephenson.mclathe.api;

/** A chat message from a player. */
public interface ChatMessage {
    Player player();

    String text();
}
