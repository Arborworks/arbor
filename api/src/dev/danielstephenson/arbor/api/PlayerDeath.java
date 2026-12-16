package dev.danielstephenson.arbor.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A player died. {@code message} is the game's own death message as plain text ("ArborBot was
 * killed by [Intentional Game Design]"); {@code damageType} is the id of the damage that killed
 * them (e.g. {@code minecraft:generic_kill}, or empty if unknown). {@code killer} is the player
 * who caused the death, if one did: the damage source's causing entity, so a player's arrow or
 * other projectile counts as its owner. A player who died of their own doing is their own killer.
 * {@code drops} are the extra drops listeners asked for with {@link #addDrop}; Arbor drops them at the
 * player's death location once every listener has run.
 *
 * @since 0.1.0
 */
public record PlayerDeath(Player player, String message, String damageType, Optional<Player> killer, List<Drop> drops) {
    /** An extra drop: {@code count} of a mod's item. */
    public record Drop(ItemHandle item, int count) {}

    public PlayerDeath {
        drops = drops == null ? new ArrayList<>() : drops;
    }

    /** A death with no extra drops yet. */
    public PlayerDeath(Player player, String message, String damageType, Optional<Player> killer) {
        this(player, message, damageType, killer, new ArrayList<>());
    }

    /** A death with no killer (keeps code written before {@code killer} was added compiling). */
    public PlayerDeath(Player player, String message, String damageType) {
        this(player, message, damageType, Optional.empty());
    }

    /**
     * Adds {@code count} of the item to what drops where the player died, besides the inventory the game drops
     * (also when keepInventory is on). Ignored (with no error) for a null item or a count below 1.
     *
     * @since 0.8.0
     */
    public void addDrop(ItemHandle item, int count) {
        if (item != null && count >= 1) {
            drops.add(new Drop(item, count));
        }
    }
}
