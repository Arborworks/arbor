package dev.danielstephenson.arbor.api;

import java.util.List;
import java.util.Optional;

/**
 * Virtual content (design A0): things a mod adds without touching the game's registries. Today
 * only items; blocks come next.
 */
public interface Content {
    /**
     * The key of the {@code minecraft:custom_data} compound on a virtual item's stack; its string
     * value is the item's id, {@code <mod>:<name>}. Fixed: other mods and tools read it.
     */
    String ID_KEY = "arbor_id";

    /**
     * Defines an item. {@code id} is {@code <mod>:<name>} with this mod's own id as the namespace
     * (lowercase letters, digits, {@code _ - . /} in the name). Defining the same id twice replaces
     * the first. Throws IllegalArgumentException for a bad id or a namespace that is not this mod's.
     */
    ItemHandle item(String id, ItemSpec spec);

    /** A defined item (of any mod), by full id. */
    Optional<ItemHandle> item(String id);

    /** The ids of all defined items, in definition order. */
    List<String> itemIds();
}
