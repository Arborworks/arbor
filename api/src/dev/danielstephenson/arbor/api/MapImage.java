package dev.danielstephenson.arbor.api;

import java.util.List;

/**
 * One picture map (see {@link MapImages}). Call every method on the server thread.
 *
 * @since 0.9.0
 */
public interface MapImage {
    /** Longest custom name {@link #give} accepts. */
    int MAX_NAME = 64;
    /** Most lore lines {@link #give} accepts. */
    int MAX_LORE_LINES = 8;
    /** Longest lore line {@link #give} accepts. */
    int MAX_LORE = 96;

    /** The game's map id; a filled map item with this {@code map_id} shows the picture. */
    int id();

    /**
     * Replaces the picture on this id: every copy, in hands, inventories and item frames, changes. Same pixel rules as
     * {@link MapImages#create}. Only pixels that differ are written, so redrawing the same picture sends nothing.
     * The pixels are converted to the nearest of the game's map colours first and nothing is changed if the array is bad.
     */
    void setPixels(int[] argb);

    /**
     * Puts a filled map of this picture in the player's inventory (what does not fit is dropped at their feet). It has
     * the id as its {@code map_id} and, when given, a custom name and lore lines; it is a plain vanilla item, so it
     * survives removal of the mod. A copy is a new item with the same id, never a new picture. Throws
     * IllegalArgumentException for a name or lore line that is too long or has a control character; a null name or an
     * empty list leaves that part out. Returns false (and logs) if the game refused.
     */
    boolean give(Player player, String name, List<String> lore);
}
