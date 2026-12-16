package dev.danielstephenson.arbor.api;

/**
 * A player's chat message before it is broadcast; {@link #cancel()} means nobody receives it.
 *
 * @since 0.1.0
 */
public interface CancellableChat extends ChatMessage, Cancellable {}
