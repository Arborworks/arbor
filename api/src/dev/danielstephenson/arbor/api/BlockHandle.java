package dev.danielstephenson.arbor.api;

/** A block a mod registered with {@link Content#registerBlock}. */
@Experimental
public interface BlockHandle {
    /** The full id, {@code <mod>:<name>}; also the id of its block item, so {@code /give} and {@code /setblock} work. */
    String id();

    /** What the block is. */
    BlockSpec spec();
}
