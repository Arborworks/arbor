package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A virtual block a mod defined with {@link Content#virtualBlock}. The world holds only the vanilla stand-in; Arbor
 * keeps the identity record (dimension, position -> {@code <mod>:<name>}) in {@code arbor-data/<mod>/blocks/}, beside
 * the world and never in it, rewritten atomically (temp file, fsync, rename).
 *
 * <p>Records are honoured only while the world still holds the stand-in state. A record whose block was changed by
 * anything else (a piston, an explosion, {@code /setblock}, a restored backup, another mod) is dropped when Arbor next
 * looks (on use, on break, on a query, and a sweep over loaded chunks); a block whose chunk is not loaded is not judged.
 * With the mod removed the world is a valid vanilla world containing the stand-in blocks.
 *
 * <p>Not to be confused with {@link BlockHandle}, the EXPERIMENTAL <em>registered</em> block.
 *
 * @since 0.8.0
 */
public interface VirtualBlock {
    /** The full id, {@code <mod>:<name>}. */
    String id();

    VirtualBlockSpec spec();

    /**
     * Sets the stand-in state at the location (the spec's stand-in when {@code state} is null) and writes the identity
     * record. {@code onlyIfReplaceable} as in {@link Server#setBlockState}. Server thread only. False when the world
     * refused (chunk not loaded, no room, the state is not this block's stand-in); then no record is written.
     */
    boolean place(Location at, String state, boolean onlyIfReplaceable);

    /**
     * Writes the record for a stand-in that is already (or should be) in the world: a mod that placed it itself, or
     * migrating its own old records. The world is <em>not</em> looked at (the block may be in a chunk that is not
     * loaded yet): if it does not hold {@code state} when Arbor next judges the record, the record is dropped and
     * {@link #onStale} fires. {@code state} null means the spec's stand-in.
     */
    void adopt(Location at, String state);

    /** True when there is a record for this block at the location and the world still holds its stand-in. */
    boolean isAt(Location at);

    /** The record at the location when it is this block and still valid. */
    java.util.Optional<VirtualBlockRecord> recordAt(Location at);

    /**
     * Clears the record at the location. With {@code clearBlock}, also turns the stand-in into air, but only while the
     * world still holds it (a block that is something else now is never touched). No item is dropped. True when a
     * record was cleared.
     */
    boolean remove(Location at, boolean clearBlock);

    /** A snapshot of this block's records, valid or not yet judged. */
    List<VirtualBlockRecord> records();

    /**
     * Called when the game placed the block's item (see {@link VirtualBlockSpec#item}). Return the final state string
     * (a stand-in state, e.g. with a facing) or null to refuse: Arbor then removes what was placed and gives the item
     * back to a survival player. Without a handler the placed state is kept.
     */
    VirtualBlock onPlace(Function<VirtualBlockPlace, String> handler);

    /**
     * Called after the game placed the block's item and Arbor wrote the record (not for {@link #place}): the mod's own
     * index can follow. Runs after {@link #onPlace}.
     */
    VirtualBlock onPlaced(Consumer<VirtualBlockRecord> handler);

    /** Called when a player right-clicks the block (before the game does; see {@link VirtualBlockUse}). */
    VirtualBlock onUse(Consumer<VirtualBlockUse> handler);

    /** Called before a player breaks the block; the handler may cancel (see {@link VirtualBlockBreak}). */
    VirtualBlock onBreak(Consumer<VirtualBlockBreak> handler);

    /** Called when Arbor drops a record because the world no longer holds the stand-in (the block is left alone). */
    VirtualBlock onStale(Consumer<VirtualBlockRecord> handler);
}
