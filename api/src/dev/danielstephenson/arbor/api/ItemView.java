package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A snapshot of an item stack, free of game types. {@code id} is the item id
 * ({@code minecraft:stone}; {@code minecraft:air} with count 0 for an empty hand). {@code arborId}
 * is the Arbor virtual-item id stored in the stack's {@code minecraft:custom_data} component under
 * the string key {@code arbor_id}, if any.
 */
public record ItemView(String id, int count, Optional<String> arborId) {
    /** The custom_data key that carries an Arbor item id. Fixed contract with the virtual-item code. */
    public static final String ARBOR_ID_KEY = "arbor_id";

    public boolean isEmpty() {
        return count <= 0;
    }
}
