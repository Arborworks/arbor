package dev.danielstephenson.arbor.api;

/**
 * A player completed an advancement (fires once, when it becomes done, not per criterion).
 * {@code advancementId} is the advancement's id ("minecraft:story/mine_stone"); {@code title} is its
 * title as plain text, or empty for advancements without a display (recipe unlocks, such as
 * "minecraft:recipes/..."), which also fire.
 *
 * @since 0.3.0
 */
public record AdvancementEarned(Player player, String advancementId, String title) {}
