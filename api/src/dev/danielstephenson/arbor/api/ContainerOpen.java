package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A menu was opened for a player: the screen packet has been sent, the menu exists. Observe only; refuse
 * with {@link Events#onBeforeContainerOpen}.
 *
 * @param player who opened it
 * @param menuType the menu type id, e.g. {@code minecraft:generic_9x3} (chest), {@code minecraft:crafting}
 * @param title the title in plain text
 * @param pos the block, when the menu came from a block entity (see {@link ContainerOpenEvent#pos()})
 * @since 0.2.0
 */
public record ContainerOpen(Player player, String menuType, String title, Optional<BlockPos> pos) {}
