package dev.danielstephenson.arbor.api;

/**
 * A player is about to break a block; {@link #cancel()} keeps the block (the client is resynced).
 *
 * @since 0.1.0
 */
public interface CancellableBlockEvent extends BlockEvent, Cancellable {}
