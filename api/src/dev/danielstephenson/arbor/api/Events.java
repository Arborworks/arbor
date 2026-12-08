package dev.danielstephenson.arbor.api;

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

    /**
     * A player died (health reached zero); fires before the death screen, drops and message are
     * handled. The player is still the old object: {@link #onPlayerRespawn} gives the new one.
     */
    void onPlayerDeath(Consumer<PlayerDeath> listener);

    /**
     * A dead player asked to respawn and now exists again in the world (not for the End exit
     * credits trip). The {@link Player} is the new game object; their uuid is unchanged.
     */
    void onPlayerRespawn(Consumer<Player> listener);

    /**
     * A living entity is about to take damage. {@code event.cancel()} refuses the hit. Players that
     * the game already treats as invulnerable (creative mode, most damage) never reach this event.
     */
    void onBeforeEntityDamage(Consumer<DamageEvent> listener);

    /** A non-player living entity died. Players are reported by {@link #onPlayerDeath}. */
    void onEntityDeath(Consumer<EntityDeath> listener);

    /** A player is about to use the item in a hand. {@code event.cancel()} refuses the use. */
    void onBeforeItemUse(Consumer<ItemUseEvent> listener);

    /** A player interacts (right-clicks) with an entity. Observe only. */
    void onEntityInteract(Consumer<EntityInteract> listener);
}
