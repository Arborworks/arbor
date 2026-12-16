package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A player is in another block (or dimension) than the last time the loader looked.
 *
 * @param player the player
 * @param from where the player was at the last check; empty the first time after joining
 * @param to where the player is now
 * @since 0.2.0
 */
public record PlayerMove(Player player, Optional<Location> from, Location to) {}
