package dev.danielstephenson.arbor.api;

import java.util.UUID;

/**
 * A version-independent view of a player. Methods that touch the world (location, teleport,
 * messages) must be called on the server thread: in events, commands and scheduler tasks.
 */
public interface Player {
    String name();

    UUID uuid();

    /** Where the player is now. */
    Location location();

    /** Moves the player, across dimensions too. False if the dimension does not exist or the game refused. */
    boolean teleport(Location to);

    /** A line in the player's chat. */
    void sendMessage(String message);

    /** Text above the hotbar (the action bar). */
    void sendActionBar(String message);

    /** A title in the middle of the screen, with an optional subtitle (null or empty for none). */
    void sendTitle(String title, String subtitle);

    /** The player's operator level, 0 (everyone) to 4 (owner). */
    int permissionLevel();

    default boolean hasPermission(int level) {
        return permissionLevel() >= level;
    }

    /**
     * Whether the player has a permission node such as {@code my-mod.fly}. Decided by a {@link PermissionProvider}
     * if a mod supplies one, else by {@code config/arbor-permissions.properties}, else by the node's default
     * operator level: the one given to {@link CommandBuilder#permission(String, int)} for this node, or 2 (game
     * masters) for a node nothing declared.
     */
    default boolean hasPermission(String node) {
        throw new UnsupportedOperationException("hasPermission(String) needs Arbor 0.7.0 or later");
    }

    /** Like {@link #hasPermission(String)} with an explicit default operator level (0 everyone to 4 owners). */
    default boolean hasPermission(String node, int defaultLevel) {
        throw new UnsupportedOperationException("hasPermission(String, int) needs Arbor 0.7.0 or later");
    }

    /** A line of rich text in the player's chat (colours, click and hover events). */
    default void sendMessage(Text message) {
        throw new UnsupportedOperationException("sendMessage(Text) needs Arbor 0.7.0 or later");
    }

    /** The stack in the player's main hand (count 0, id {@code minecraft:air} when empty). */
    ItemView heldItem();

    /**
     * Puts {@code count} of the item (id such as {@code minecraft:stone}) in the inventory; what does not fit
     * is dropped at the player's feet. Throws IllegalArgumentException for an unknown item id or count below 1.
     */
    void give(String itemId, int count);

    /**
     * Removes up to {@code count} of the item from the player's inventory (main slots, not armor or
     * offhand) and returns how many were removed (0 for an unknown item or none held).
     */
    int take(String itemId, int count);

    /**
     * Removes up to {@code count} items whose {@code arbor_id} is {@code arborId} (for example
     * {@code "my-mod:coin"}; see {@link ItemView#ARBOR_ID_KEY}) from the main slots, whatever vanilla item stands
     * in for them, and returns how many were removed. Plain stacks of the stand-in item without that arbor_id
     * are never touched (unlike {@link #take}, which matches the vanilla id only).
     */
    int takeArbor(String arborId, int count);

    /** How many items with this {@code arbor_id} are in the main slots (not armor or offhand). */
    int countArbor(String arborId);

    /** Removes up to {@code count} from the stack in the main hand and returns how many were removed (0 when empty). */
    int shrinkHeld(int count);

    /**
     * The stacks in the player's 36 main inventory slots (not armor or offhand), one {@link ItemView} per
     * occupied slot, in slot order, each with its {@link ItemView#slot()}. A snapshot: changing the
     * inventory afterwards does not change it. Server thread only.
     *
     * @since 0.8.0
     */
    default java.util.List<ItemView> inventory() {
        throw new UnsupportedOperationException("Player.inventory needs Arbor 0.8.0 or later");
    }

    /**
     * Removes up to {@code count} from the stack in main inventory slot {@code slot} (0-35, see
     * {@link ItemView#slot()}) and returns how many were removed (0 for an empty slot or count below 1).
     * Throws IllegalArgumentException for a slot outside 0-35. Server thread only.
     *
     * @since 0.8.0
     */
    default int shrinkSlot(int slot, int count) {
        throw new UnsupportedOperationException("Player.shrinkSlot needs Arbor 0.8.0 or later");
    }

    /**
     * Drops {@code count} of a mod's item as item entities at the player's feet (several stacks if it is more
     * than one stack), without touching the inventory; for "what does not fit drops at your feet". Throws
     * IllegalArgumentException for a count below 1. Server thread only.
     *
     * @since 0.8.0
     */
    default void dropItem(ItemHandle item, int count) {
        throw new UnsupportedOperationException("Player.dropItem needs Arbor 0.8.0 or later");
    }

    /**
     * A sidebar only this player sees (packets to this player's connection only; the shared scoreboard
     * and other players are untouched). It takes the slot from {@link Server#sidebar()} for this player
     * until {@link Sidebar#clear()}, which gives the slot back to the shared sidebar if it is showing.
     * The sidebar is forgotten when the player leaves. Server thread only.
     */
    Sidebar sidebar();

    /**
     * Unlocks recipes in this player's recipe book (vanilla or a mod's {@link Content#recipe}, by full id such as
     * {@code my-mod:ruby}) and returns how many were newly unlocked. Ids the server does not know are skipped.
     * Server thread only.
     */
    default int awardRecipes(String... recipeIds) {
        throw new UnsupportedOperationException("awardRecipes needs Arbor 0.6.0 or later");
    }

    /**
     * Opens a server-driven screen on this player's client, built from the same tree as {@link Client#openScreen}
     * (the handlers on {@code screen} are ignored; {@code events} gets what the player does). Only after the
     * player's Arbor said hello. A newer screen past the per-player limit closes the older one. Without client
     * support the result has a status such as NO_ARBOR instead of an exception.
     */
    default ScreenSession openScreen(UiScreen screen, ScreenEvents events) {
        throw new UnsupportedOperationException("Player.openScreen needs Arbor 0.7.0 or later");
    }

    /**
     * Plays a vanilla sound (such as {@code minecraft:block.note_block.pling}) to this player only, at their
     * position. {@code volume} 1 is normal (above 1 carries further, up to 10; higher is lowered to 10); {@code pitch} 0.5 to 2 (1 is normal).
     * Throws IllegalArgumentException for an unknown sound id. Needs no client mod.
     *
     * @since 0.8.0
     */
    default void playSound(String soundId, float volume, float pitch) {
        throw new UnsupportedOperationException("Player.playSound needs Arbor 0.8.0 or later");
    }

    /**
     * Plays a vanilla sound to this player only, as if it came from {@code at} (their client ignores the
     * dimension of {@code at}). Throws IllegalArgumentException for an unknown sound id.
     *
     * @since 0.8.0
     */
    default void playSound(Location at, String soundId, float volume, float pitch) {
        throw new UnsupportedOperationException("Player.playSound needs Arbor 0.8.0 or later");
    }

    /**
     * Shows a vanilla particle (such as {@code minecraft:flame}) to this player only. {@code count} particles are
     * scattered up to {@code spread} blocks around {@code at} on each axis; {@code speed} is the particles'
     * speed (0 for most is still). Only particles without extra data (not dust, block, item...) are supported;
     * throws IllegalArgumentException for an unknown or data-carrying particle id. Needs no client mod.
     *
     * @since 0.8.0
     */
    default void spawnParticle(Location at, String particleId, int count, double spread, double speed) {
        throw new UnsupportedOperationException("Player.spawnParticle needs Arbor 0.8.0 or later");
    }

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();

    /** True when the player is in creative mode ({@code Player.isCreative}). Needs Arbor 0.8.0 or later. */
    default boolean creative() {
        throw new UnsupportedOperationException("creative() needs Arbor 0.8.0 or later");
    }

    /** True while the player holds sneak ({@code Entity.isShiftKeyDown}). Needs Arbor 0.8.0 or later. */
    default boolean sneaking() {
        throw new UnsupportedOperationException("sneaking() needs Arbor 0.8.0 or later");
    }
}
