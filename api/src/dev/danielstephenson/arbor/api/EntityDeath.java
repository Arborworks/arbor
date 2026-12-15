package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A non-player living entity died (the game has decided; loot is not dropped yet). Player deaths
 * are reported by {@code onPlayerDeath}. {@code killer} is the player who caused the death, if one did.
 *
 * @since 0.1.0
 */
public record EntityDeath(EntityRef entity, Optional<Player> killer, String damageType) {}
