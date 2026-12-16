package dev.danielstephenson.arbor.api;

import java.util.UUID;

/**
 * A version-independent view of a player. Methods that touch the world (location, teleport,
 * messages) must be called on the server thread: in events, commands and scheduler tasks.
 *
 * @since 0.1.0
 */
public interface Player {
    /** The player's name as the game shows it. */
    String name();

    /** The player's unique id; stable across name changes, so key saved data by it. */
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

    /** True when {@link #permissionLevel()} is at least {@code level} (0 everyone to 4 owners). For named permissions use {@link #hasPermission(String)}. */
    default boolean hasPermission(int level) {
        return permissionLevel() >= level;
    }

    /**
     * Whether the player has a permission node such as {@code my-mod.fly}. Decided by a {@link PermissionProvider}
     * if a mod supplies one, else by {@code config/arbor-permissions.properties}, else by the node's default
     * operator level: the one given to {@link CommandBuilder#permission(String, int)} for this node, or 2 (game
     * masters) for a node nothing declared.
     *
     * @since 0.7.0
     */
    default boolean hasPermission(String node) {
        throw new UnsupportedOperationException("hasPermission(String) needs Arbor 0.7.0 or later");
    }

    /**
     * Like {@link #hasPermission(String)} with an explicit default operator level (0 everyone to 4 owners).
     *
     * @since 0.7.0
     */
    default boolean hasPermission(String node, int defaultLevel) {
        throw new UnsupportedOperationException("hasPermission(String, int) needs Arbor 0.7.0 or later");
    }

    /**
     * A line of rich text in the player's chat (colours, click and hover events).
     *
     * @since 0.7.0
     */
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
     *
     * @since 0.6.0
     */
    default int awardRecipes(String... recipeIds) {
        throw new UnsupportedOperationException("awardRecipes needs Arbor 0.6.0 or later");
    }

    /**
     * Opens a server-driven screen on this player's client, built from the same tree as {@link Client#openScreen}
     * (the handlers on {@code screen} are ignored; {@code events} gets what the player does). Only after the
     * player's Arbor said hello. A newer screen past the per-player limit closes the older one. Without client
     * support the result has a status such as NO_ARBOR instead of an exception.
     *
     * @since 0.7.0
     */
    default ScreenSession openScreen(UiScreen screen, ScreenEvents events) {
        throw new UnsupportedOperationException("Player.openScreen needs Arbor 0.7.0 or later");
    }

    /**
     * Shows a form on this player's <b>unmodified</b> client, using the game's own dialog screen, and calls
     * {@code onAnswer} once with what the player entered and which button was pressed. Works for every client
     * of the game version (no Arbor client needed). Escape (when {@link DialogSpec#canClose}) or leaving answers
     * nothing; the callback then never runs. A client cannot answer a dialog it was not shown, answer twice, or send
     * values the spec does not allow: such answers are dropped. Unanswered dialogs expire after 10 minutes, at most 8
     * are open per player (the oldest is forgotten). Nothing is saved to the world. Server thread only.
     *
     * @since 0.8.0
     */
    default DialogHandle showDialog(DialogSpec spec, java.util.function.Consumer<DialogAnswer> onAnswer) {
        throw new UnsupportedOperationException("Player.showDialog needs Arbor 0.8.0 or later");
    }

    /** The game object, for mods that accept a dependency on one game version. */
    Object handle();

    /**
     * True when the player is in creative mode ({@code Player.isCreative}). Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default boolean creative() {
        throw new UnsupportedOperationException("creative() needs Arbor 0.8.0 or later");
    }

    /**
     * True while the player holds sneak ({@code Entity.isShiftKeyDown}). Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default boolean sneaking() {
        throw new UnsupportedOperationException("sneaking() needs Arbor 0.8.0 or later");
    }
}
