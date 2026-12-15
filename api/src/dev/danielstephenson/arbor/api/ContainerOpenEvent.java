package dev.danielstephenson.arbor.api;

import java.util.Optional;

/**
 * A player is about to open a menu (chest, barrel, furnace, crafting table, villager trade, ...),
 * before the game builds it. {@link #cancel()} makes the game answer "nothing opened": no screen, no
 * sound, no lid animation. Menus opened by other paths (a horse or nautilus inventory, a held item such as
 * a book, a command block) are not reported.
 *
 * @since 0.2.0
 */
public interface ContainerOpenEvent extends Cancellable {
    Player player();

    /** The menu's title as the player would see it ("Chest", "Barrel"), in plain text. */
    String title();

    /**
     * The block when the game gives the menu from a block entity (single chest, barrel, furnace, hopper,
     * shulker box, ...); empty for the rest (double chests, the crafting table, villagers).
     */
    Optional<BlockPos> pos();
}
