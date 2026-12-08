package dev.danielstephenson.mclathe.api;

/** A player acting on a block. */
public interface BlockEvent {
    Player player();

    BlockPos pos();
}
