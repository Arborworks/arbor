package dev.danielstephenson.mclathe.api;

import java.util.function.Consumer;

/**
 * Server event registration. Listeners run on the server thread; a listener that throws is logged
 * and skipped, and the server keeps running. On the client these never fire.
 */
public interface Events {
    /** After the dedicated server finished starting (worlds loaded, port bound). */
    void onServerStarted(Consumer<Server> listener);

    /** At the start of every server tick (20 per second when the server keeps up). */
    void onTick(Consumer<Server> listener);

    /** After a player has been placed in the world. */
    void onPlayerJoin(Consumer<Player> listener);

    /** A player left (disconnected or was kicked), before they are removed from the world. */
    void onPlayerLeave(Consumer<Player> listener);

    /**
     * A player is about to place a block from an item, before any change. {@code event.cancel()}
     * keeps the item and the world as they were: the game takes its own "could not place" path and
     * resends the block to the client. Placements without a player (dispensers) do not fire.
     */
    void onBeforeBlockPlace(Consumer<CancellableBlockEvent> listener);

    /** When the server begins to stop. */
    void onServerStopping(Consumer<Server> listener);

    /** A player used (right-clicked) a block, before the game handles it. Observe only. */
    void onBlockUse(Consumer<BlockEvent> listener);

    /** A player broke a block (after the game removed it). */
    void onBlockBreak(Consumer<BlockEvent> listener);

    /** A player's chat message, as it is broadcast. Observe only. */
    void onChat(Consumer<ChatMessage> listener);

    /**
     * A player is about to break a block (before any change). {@code event.cancel()} keeps the
     * block: the game takes its own "may not break" path and resends the block to the client.
     * {@link #onBlockBreak} does not fire for a cancelled break.
     */
    void onBeforeBlockBreak(Consumer<CancellableBlockEvent> listener);

    /**
     * A player's chat message, before it is broadcast. {@code message.cancel()} drops it: nobody,
     * the sender included, receives it, and {@link #onChat} does not fire.
     */
    void onBeforeChat(Consumer<CancellableChat> listener);
}
