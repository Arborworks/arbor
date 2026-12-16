package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A snapshot of an item stack, free of game types. {@code id} is the item id
 * ({@code minecraft:stone}; {@code minecraft:air} with count 0 for an empty hand). {@code arborId}
 * is the Arbor virtual-item id stored in the stack's {@code minecraft:custom_data} component under
 * the string key {@code arbor_id}, if any. {@code slot} is the index in the player's 36 main inventory slots
 * (0-8 the hotbar, 9-35 the rest) when the view came from {@link Player#inventory()}, else -1.
 *
 * @since 0.1.0
 */
public record ItemView(String id, int count, Optional<String> arborId, int slot) {
    /** A stack that is not in a numbered inventory slot (the held item, a UI icon): {@code slot} is -1. */
    public ItemView(String id, int count, Optional<String> arborId) {
        this(id, count, arborId, -1);
    }

    /** The custom_data key that carries an Arbor item id. Fixed contract with the virtual-item code. */
    public static final String ARBOR_ID_KEY = "arbor_id";

    public boolean isEmpty() {
        return count <= 0;
    }
}
