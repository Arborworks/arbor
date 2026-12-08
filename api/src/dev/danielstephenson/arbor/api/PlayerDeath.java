package dev.danielstephenson.arbor.api;

/**
 * A player died. {@code message} is the game's own death message as plain text ("ArborBot was
 * killed by [Intentional Game Design]"); {@code damageType} is the id of the damage that killed
 * them (e.g. {@code minecraft:generic_kill}, or empty if unknown).
 */
public record PlayerDeath(Player player, String message, String damageType) {}
