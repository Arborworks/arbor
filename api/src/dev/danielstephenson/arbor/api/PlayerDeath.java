package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A player died. {@code message} is the game's own death message as plain text ("ArborBot was
 * killed by [Intentional Game Design]"); {@code damageType} is the id of the damage that killed
 * them (e.g. {@code minecraft:generic_kill}, or empty if unknown). {@code killer} is the player
 * who caused the death, if one did: the damage source's causing entity, so a player's arrow or
 * other projectile counts as its owner. A player who died of their own doing is their own killer.
 */
public record PlayerDeath(Player player, String message, String damageType, Optional<Player> killer) {
    /** A death with no killer (keeps code written before {@code killer} was added compiling). */
    public PlayerDeath(Player player, String message, String damageType) {
        this(player, message, damageType, Optional.empty());
    }
}
