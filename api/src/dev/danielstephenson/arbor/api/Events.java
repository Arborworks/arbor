package dev.danielstephenson.arbor.api;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Server event registration. Listeners run on the server thread; a listener that throws is logged
 * and skipped, and the server keeps running. On the client these never fire.
 *
 * @since 0.1.0
 */
public interface Events {
    /** After the dedicated server finished starting (worlds loaded, port bound). */
    void onServerStarted(Consumer<Server> listener);

    /**
     * A full world save finished: autosave, {@code /save-all} (also with {@code flush}) and the save
     * when the server stops (then {@link WorldSaved#shutdown()} is true). Fires once per save.
     */
    void onWorldSaved(Consumer<WorldSaved> listener);

    /** A player completed an advancement (once, when it becomes done). */
    void onAdvancement(Consumer<AdvancementEarned> listener);

    /**
     * The last player left and nobody is online (one tick later, so {@code server.players()} is empty
     * in the listener). Does not fire while the server is stopping.
     */
    void onServerEmpty(Consumer<Server> listener);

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

    /**
     * An entity came into a loaded chunk and is tracked by the world: a chunk loaded with it, it was spawned, or it
     * arrived from another dimension. Not for players (see {@link #onPlayerJoin}). The handle is live; read what
     * you stored for its uuid ({@link ModContext#entityData}) to re-attach behaviour. Fires on the server thread,
     * in the middle of chunk loading, so keep the work short. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default void onEntityLoad(Consumer<EntityHandle> listener) {
        throw new UnsupportedOperationException("onEntityLoad needs Arbor 0.8.0 or later");
    }

    /**
     * An entity left the tracked world: its chunk unloaded (it is saved with the chunk), it died, it was removed or it
     * left for another dimension. Not for players. The entity is still readable inside the callback, and its mod
     * data stays. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default void onEntityUnload(Consumer<EntityHandle> listener) {
        throw new UnsupportedOperationException("onEntityUnload needs Arbor 0.8.0 or later");
    }

    /**
     * An entity is gone for good: it died or was discarded (not an unload and not a dimension change). It fires
     * after {@link #onEntityUnload}; right after all listeners ran, Arbor deletes every mod's
     * {@link ModContext#entityData} for that uuid. Not for players. Needs Arbor 0.8.0 or later.
     *
     * @since 0.8.0
     */
    default void onEntityRemove(Consumer<EntityHandle> listener) {
        throw new UnsupportedOperationException("onEntityRemove needs Arbor 0.8.0 or later");
    }

    /**
     * A player right-clicks an entity, before the entity or the held item reacts (see {@link EntityInteractEvent}).
     * {@code event.cancel()} makes the game answer "nothing happened": no milking, shearing, saddling, trading or
     * item-frame rotation. {@link #onEntityInteract} still fires first and also sees a cancelled click. The default
     * does nothing, so existing {@code Events} implementations still compile.
     */
    default void onBeforeEntityInteract(Consumer<EntityInteractEvent> listener) {}

    /**
     * A player's chat message is about to be shown to everyone: a mod may change the displayed text (a nation tag,
     * colours) without touching the signed original (see {@link ChatFormatEvent} for what clients see). Needs Arbor
     * 0.8.0 or later.
     */
    default void onChatFormat(Consumer<ChatFormatEvent> listener) {
        throw new UnsupportedOperationException("onChatFormat needs Arbor 0.8.0 or later");
    }

    /**
     * An entity is about to ride another (see {@link EntityMountEvent}); {@code event.cancel()} refuses. Needs Arbor
     * 0.8.0 or later.
     */
    default void onBeforeMount(Consumer<EntityMountEvent> listener) {
        throw new UnsupportedOperationException("onBeforeMount needs Arbor 0.8.0 or later");
    }

    /**
     * Two animals are about to breed (see {@link EntityBreedEvent}); {@code event.cancel()} stops the baby. Needs
     * Arbor 0.8.0 or later.
     */
    default void onBeforeEntityBreed(Consumer<EntityBreedEvent> listener) {
        throw new UnsupportedOperationException("onBeforeEntityBreed needs Arbor 0.8.0 or later");
    }

    /** Two animals have bred; the baby exists (see {@link EntityBreed}). Observe only. Needs Arbor 0.8.0 or later. */
    default void onEntityBreed(Consumer<EntityBreed> listener) {
        throw new UnsupportedOperationException("onEntityBreed needs Arbor 0.8.0 or later");
    }

    /**
     * An explosion is about to destroy blocks (see {@link ExplosionEvent}): cancel it, or remove blocks from
     * {@code event.blocks()}. Needs Arbor 0.6.0 or later.
     *
     * @since 0.6.0
     */
    default void onBeforeExplosion(Consumer<ExplosionEvent> listener) {
        throw new UnsupportedOperationException("onBeforeExplosion needs Arbor 0.6.0 or later");
    }

    /**
     * A piston is about to move blocks (see {@link PistonMoveEvent}); cancelling stops it. Needs Arbor 0.6.0 or later.
     *
     * @since 0.6.0
     */
    default void onBeforePistonMove(Consumer<PistonMoveEvent> listener) {
        throw new UnsupportedOperationException("onBeforePistonMove needs Arbor 0.6.0 or later");
    }

    /**
     * Fire is about to spread to or burn a block (see {@link FireSpreadEvent}). Needs Arbor 0.6.0 or later.
     *
     * @since 0.6.0
     */
    default void onBeforeFireSpread(Consumer<FireSpreadEvent> listener) {
        throw new UnsupportedOperationException("onBeforeFireSpread needs Arbor 0.6.0 or later");
    }

    /**
     * A player right-clicks a block, before the game handles it (see {@link BlockInteractEvent}).
     * {@code event.cancel()} keeps doors, chests, levers and item use on the block from happening.
     * {@link #onBlockUse} does not fire for a cancelled click.
     */
    void onBeforeBlockInteract(Consumer<BlockInteractEvent> listener);

    /**
     * A player is about to open a menu (see {@link ContainerOpenEvent}); {@code event.cancel()} keeps it shut.
     * {@link #onContainerOpen} does not fire for a refused one.
     */
    void onBeforeContainerOpen(Consumer<ContainerOpenEvent> listener);

    /** A menu was opened for a player, with its menu type id (see {@link ContainerOpen}). Observe only. */
    void onContainerOpen(Consumer<ContainerOpen> listener);

    /**
     * A player is in another block (or dimension) than at the last check. The loader checks every
     * {@value #MOVE_CHECK_TICKS} ticks (a quarter second), so a listener runs at most five times a
     * second per player, however fast they move, and a trip through a block and back between two
     * checks is not seen. Joining counts as a move (with {@link PlayerMove#from()} empty); so does a teleport.
     */
    void onPlayerMove(Consumer<PlayerMove> listener);

    /** Ticks between two position checks for {@link #onPlayerMove}. */
    int MOVE_CHECK_TICKS = 5;

    /**
     * A player's block position entered {@code box} in {@code dimension} (also: joined inside it,
     * teleported into it). {@code name} labels the area in the log if the listener throws.
     * Built on {@link #onPlayerMove}, so the check interval is {@link #MOVE_CHECK_TICKS} ticks.
     */
    default void onEnterArea(String name, String dimension, Box box, Consumer<Player> listener) {
        Set<UUID> inside = new HashSet<>();
        onPlayerMove(e -> {
            boolean now = inArea(e.to(), dimension, box);
            if (now && inside.add(e.player().uuid())) {
                callArea(name, listener, e.player());
            } else if (!now) {
                inside.remove(e.player().uuid());
            }
        });
        onPlayerLeave(p -> inside.remove(p.uuid()));
    }

    /**
     * A player's block position left {@code box} in {@code dimension} (also: teleported out of it, or
     * disconnected while inside; not for a player who has not been inside since joining).
     */
    default void onLeaveArea(String name, String dimension, Box box, Consumer<Player> listener) {
        Set<UUID> inside = new HashSet<>();
        onPlayerMove(e -> {
            boolean now = inArea(e.to(), dimension, box);
            if (now) {
                inside.add(e.player().uuid());
            } else if (inside.remove(e.player().uuid())) {
                callArea(name, listener, e.player());
            }
        });
        onPlayerLeave(p -> {
            if (inside.remove(p.uuid())) {
                callArea(name, listener, p);
            }
        });
    }

    private static boolean inArea(Location at, String dimension, Box box) {
        return at.dimension().equals(dimension) && box.contains(at.blockPos());
    }

    private static void callArea(String name, Consumer<Player> listener, Player player) {
        try {
            listener.accept(player);
        } catch (RuntimeException e) {
            throw new RuntimeException("area " + name + ": " + e, e);
        }
    }
}
