package dev.danielstephenson.arbor.api;

import java.util.Optional;
import java.util.UUID;

/**
 * A game-type-free view of an entity: its type id ({@code minecraft:pig}), its uuid and, when it is
 * a player, the {@link Player}. Valid on the server thread during the event.
 *
 * @since 0.1.0
 */
public interface EntityRef {
    /** The entity type id, e.g. {@code minecraft:zombie} or {@code minecraft:player}. */
    String typeId();

    /** The entity's unique id; stable while the entity exists. */
    UUID uuid();

    /** The player, if this entity is one. */
    Optional<Player> player();

    default boolean isPlayer() {
        return player().isPresent();
    }

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();
}
