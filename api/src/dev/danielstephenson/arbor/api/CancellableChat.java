package dev.danielstephenson.arbor.api;

/** A player's chat message before it is broadcast; {@link #cancel()} means nobody receives it. */
public interface CancellableChat extends ChatMessage, Cancellable {}
