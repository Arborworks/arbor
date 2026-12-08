package dev.danielstephenson.arbor.api;

/** A virtual item a mod defined with {@link Content#item}. */
public interface ItemHandle {
    /** The full id, {@code <mod>:<name>}. */
    String id();

    /** What the item looks like. */
    ItemSpec spec();

    /**
     * Puts {@code count} of the item in the player's inventory (what does not fit is dropped at their
     * feet). The stack is a plain stand-in item whose {@code custom_data} holds {@link Content#ID_KEY}
     * = the id. Server thread only. Returns false (and logs) if the game refused, e.g. the stand-in
     * is not a vanilla item.
     */
    boolean give(Player player, int count);
}
