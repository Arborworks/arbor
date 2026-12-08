package dev.danielstephenson.mclathe.api;

/** A player is about to break a block; {@link #cancel()} keeps the block (the client is resynced). */
public interface CancellableBlockEvent extends BlockEvent, Cancellable {}
