package dev.danielstephenson.arbor.api;

/**
 * A player right-clicked (interacted with) an entity, before the game handles it. Observe only.
 *
 * @since 0.1.0
 */
public record EntityInteract(Player player, EntityRef entity) {}
