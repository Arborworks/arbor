package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Hand;
import dev.danielstephenson.arbor.api.BlockEvent;
import dev.danielstephenson.arbor.api.BlockInteractEvent;
import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.ContainerOpen;
import dev.danielstephenson.arbor.api.ContainerOpenEvent;
import dev.danielstephenson.arbor.api.CancellableBlockEvent;
import dev.danielstephenson.arbor.api.CancellableChat;
import dev.danielstephenson.arbor.api.ChatMessage;
import dev.danielstephenson.arbor.api.DamageEvent;
import dev.danielstephenson.arbor.api.EntityDeath;
import dev.danielstephenson.arbor.api.EntityInteract;
import dev.danielstephenson.arbor.api.EntityInteractEvent;
import dev.danielstephenson.arbor.api.ChatFormatEvent;
import dev.danielstephenson.arbor.api.EntityBreed;
import dev.danielstephenson.arbor.api.EntityBreedEvent;
import dev.danielstephenson.arbor.api.EntityHandle;
import dev.danielstephenson.arbor.api.Text;
import dev.danielstephenson.arbor.api.EntityMountEvent;
import dev.danielstephenson.arbor.api.EntityRef;
import dev.danielstephenson.arbor.api.ExplosionEvent;
import dev.danielstephenson.arbor.api.FireSpreadEvent;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.PistonMoveEvent;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import dev.danielstephenson.arbor.api.HudCanvas;
import dev.danielstephenson.arbor.api.ItemUseEvent;
import dev.danielstephenson.arbor.api.ItemView;
import dev.danielstephenson.arbor.api.PlayerDeath;
import java.util.Optional;
import java.util.UUID;
import dev.danielstephenson.arbor.api.Player;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Version-independent views of game objects. Every game name used here was read from the 26.3 jars
 * with javap (docs/hooks.md). Reflection keeps the agent free of compile-time game dependencies; a
 * lookup that fails gives a fallback value instead of an exception.
 */
final class Facades {
    private static final PlayerSidebars SIDEBARS = new PlayerSidebars();

    private Facades() {}

    /**
     * A player facade. World calls go through {@link GameAccess}; when the game lacks something they
     * throw IllegalStateException into the mod (the dispatcher logs it), never into the game.
     */
    static Player player(Object handle) {
        if (handle == null) {
            return null;
        }
        return new Player() {
            @Override public String name() { return playerName(handle); }
            @Override public java.util.UUID uuid() { return GameAccess.uuid(handle); }
            @Override public dev.danielstephenson.arbor.api.Location location() { return GameAccess.location(handle); }
            @Override public boolean teleport(dev.danielstephenson.arbor.api.Location to) {
                return to != null && GameAccess.teleport(handle, to);
            }
            @Override public void sendMessage(String message) { GameAccess.sendSystem(handle, message, false); }
            @Override public void sendActionBar(String message) { GameAccess.sendSystem(handle, message, true); }
            @Override public void sendTitle(String title, String subtitle) { GameAccess.sendTitle(handle, title, subtitle); }
            @Override public void sendMessage(dev.danielstephenson.arbor.api.Text text) {
                GameAccess.sendComponent(handle, GameText.component(handle, text));
            }
            @Override public boolean hasPermission(String node) {
                return Permissions.checkPlayer(handle, node, Permissions.defaultLevel(node));
            }
            @Override public boolean hasPermission(String node, int defaultLevel) {
                return Permissions.checkPlayer(handle, node, defaultLevel);
            }
            @Override public int permissionLevel() { return GameAccess.permissionLevel(handle); }
            @Override public dev.danielstephenson.arbor.api.ItemView heldItem() {
                return GameAccess.itemView(GameAccess.mainHandItem(handle));
            }
            @Override public void give(String itemId, int count) { GameAccess.give(handle, itemId, count); }
            @Override public int take(String itemId, int count) { return GameAccess.take(handle, itemId, count); }
            @Override public int takeArbor(String arborId, int count) { return GameAccess.takeArbor(handle, arborId, count); }
            @Override public int countArbor(String arborId) { return GameAccess.countArbor(handle, arborId); }
            @Override public int shrinkHeld(int count) { return GameAccess.shrinkHeld(handle, count); }
            @Override public java.util.List<dev.danielstephenson.arbor.api.ItemView> inventory() { return GameAccess.inventory(handle); }
            @Override public int shrinkSlot(int slot, int count) { return GameAccess.shrinkSlot(handle, slot, count); }
            @Override public void dropItem(dev.danielstephenson.arbor.api.ItemHandle item, int count) {
                if (item == null || count < 1) {
                    throw new IllegalArgumentException("dropItem needs an item and a count of at least 1");
                }
                ItemAccess.drop(handle, item.spec(), item.id(), count);
            }
            @Override public boolean creative() { return Boolean.TRUE.equals(call(handle, "isCreative")); }
            @Override public boolean sneaking() { return Boolean.TRUE.equals(call(handle, "isShiftKeyDown")); }
            @Override public dev.danielstephenson.arbor.api.Sidebar sidebar() { return SIDEBARS.of(handle); }
            @Override public int awardRecipes(String... recipeIds) { return GameAccess.awardRecipes(handle, recipeIds); }
            @Override public dev.danielstephenson.arbor.api.ScreenSession openScreen(dev.danielstephenson.arbor.api.UiScreen screen,
                                                                                    dev.danielstephenson.arbor.api.ScreenEvents events) {
                return ServerScreens.active().open(this, screen, events);
            }
            @Override public dev.danielstephenson.arbor.api.DialogHandle showDialog(dev.danielstephenson.arbor.api.DialogSpec spec,
                                                                                     java.util.function.Consumer<dev.danielstephenson.arbor.api.DialogAnswer> onAnswer) {
                return GameDialogs.show(handle, spec, onAnswer);
            }
            @Override public Object handle() { return handle; }
            @Override public boolean equals(Object o) { return o instanceof Player p && p.handle() == handle; }
            @Override public int hashCode() { return System.identityHashCode(handle); }
            @Override public String toString() { return name(); }
        };
    }

    /**
     * The mod's values in this player's own save (scoreboard tags, see {@link PlayerSaveTags}). Unsupported (reads empty,
     * writes throw) for a null player, one that is not a game player, or a game without the tag methods.
     */
    static dev.danielstephenson.arbor.api.PlayerSave playerSave(String modId, Player player) {
        Object handle = player == null ? null : player.handle();
        if (handle == null || !GameAccess.isServerPlayer(handle)) {
            return dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED;
        }
        try {
            if (!(Reflect.call(handle, "entityTags") instanceof java.util.Set<?>)) {
                return dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED;
        }
        return new PlayerSaveTags(modId, new PlayerSaveTags.Tags() {
            @Override public java.util.Set<String> all() {
                try {
                    return java.util.Set.copyOf(((java.util.Set<?>) Reflect.call(handle, "entityTags")).stream().map(String::valueOf).toList());
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("entityTags is not available on this game version: " + e, e);
                }
            }
            @Override public boolean add(String tag) { return Boolean.TRUE.equals(callWith(handle, "addTag", tag)); }
            @Override public boolean remove(String tag) { return Boolean.TRUE.equals(callWith(handle, "removeTag", tag)); }
        }, () -> flushPlayer(handle));
    }

    /** {@code PlayerDataStorage.save(player)}: what the game's own autosave calls for this player's file (26.3: PlayerList.playerIo). */
    private static boolean flushPlayer(Object handle) {
        try {
            Object server = Reflect.call(Reflect.call(handle, "level"), "getServer");
            Object io = field(Reflect.call(server, "getPlayerList"), "playerIo");
            if (io == null) {
                return false;
            }
            Reflect.call(io, "save", handle);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** An entity view; a player entity also gives its {@link Player}. */
    static EntityRef entity(Object handle) {
        if (handle == null) {
            return null;
        }
        Player p = GameAccess.isServerPlayer(handle) ? player(handle) : null;
        return new EntityRef() {
            @Override public String typeId() { return GameAccess.entityTypeId(handle); }
            @Override public UUID uuid() { return GameAccess.uuid(handle); }
            @Override public Optional<Player> player() { return Optional.ofNullable(p); }
            @Override public Object handle() { return handle; }
            @Override public String toString() { return typeId() + " " + uuid(); }
        };
    }

    /** A live, mutable entity view (see {@link EntityHandle}); null for a null entity. */
    static EntityHandle entityHandle(Object handle) {
        if (handle == null) {
            return null;
        }
        EntityRef ref = entity(handle);
        return new EntityHandle() {
            @Override public String typeId() { return ref.typeId(); }
            @Override public UUID uuid() { return ref.uuid(); }
            @Override public Optional<Player> player() { return ref.player(); }
            @Override public Object handle() { return handle; }
            @Override public dev.danielstephenson.arbor.api.Location location() { return GameAccess.location(handle); }
            @Override public boolean alive() { return Boolean.TRUE.equals(call(handle, "isAlive")); }
            @Override public boolean teleport(dev.danielstephenson.arbor.api.Location to) {
                return to != null && GameAccess.teleport(handle, to);
            }
            @Override public Optional<String> customName() {
                Object name = call(handle, "getCustomName");
                return name == null ? Optional.empty() : Optional.of(String.valueOf(call(name, "getString")));
            }
            @Override public void setCustomName(String name) {
                set(handle, "setCustomName", GameAccess.text(handle, name));
                set(handle, "setCustomNameVisible", true);
            }
            @Override public void clearCustomName() {
                set(handle, "setCustomName", (Object) null);
                set(handle, "setCustomNameVisible", false);
            }
            @Override public boolean customNameVisible() { return Boolean.TRUE.equals(call(handle, "isCustomNameVisible")); }
            @Override public void setCustomNameVisible(boolean visible) { set(handle, "setCustomNameVisible", visible); }
            @Override public boolean persistent() { return Boolean.TRUE.equals(call(handle, "isPersistenceRequired")); }
            @Override public boolean setPersistent(boolean persistent) {
                if (!isMob()) {
                    return false;
                }
                if (persistent) {
                    set(handle, "setPersistenceRequired");
                    return true;
                }
                // Mob has no public way back: the private flag that setPersistenceRequired sets
                try {
                    Class<?> mob = Class.forName("net.minecraft.world.entity.Mob", false, handle.getClass().getClassLoader());
                    Field f = mob.getDeclaredField("persistenceRequired");
                    f.setAccessible(true);
                    f.setBoolean(handle, false);
                    return true;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    return false;
                }
            }
            @Override public boolean aiEnabled() { return !Boolean.TRUE.equals(call(handle, "isNoAi")); }
            @Override public boolean setAiEnabled(boolean enabled) {
                if (!isMob()) {
                    return false;
                }
                set(handle, "setNoAi", !enabled);
                return true;
            }
            @Override public boolean invulnerable() { return Boolean.TRUE.equals(call(handle, "isPermanentlyInvulnerable")); }
            @Override public void setInvulnerable(boolean invulnerable) { set(handle, "setPermanentlyInvulnerable", invulnerable); }
            @Override public java.util.Set<String> tags() {
                Object t = call(handle, "entityTags");
                return t instanceof java.util.Set<?> s ? java.util.Set.copyOf(s.stream().map(String::valueOf).toList()) : java.util.Set.of();
            }
            @Override public boolean addTag(String tag) { return Boolean.TRUE.equals(callWith(handle, "addTag", tag)); }
            @Override public boolean removeTag(String tag) { return Boolean.TRUE.equals(callWith(handle, "removeTag", tag)); }
            @Override public dev.danielstephenson.arbor.api.Vec3 velocity() { return WorldAccess.velocity(handle); }
            @Override public void setVelocity(dev.danielstephenson.arbor.api.Vec3 velocity) { WorldAccess.setVelocity(handle, velocity); }
            @Override public boolean onGround() { return WorldAccess.onGround(handle); }
            @Override public int ageTicks() { return WorldAccess.ageTicks(handle); }
            @Override public Optional<dev.danielstephenson.arbor.api.ItemView> itemStack() { return WorldAccess.itemStack(handle); }
            @Override public boolean extendItemLifetime() { return WorldAccess.extendItemLifetime(handle); }
            @Override public void remove() { WorldAccess.remove(handle); }
            @Override public boolean moveTo(dev.danielstephenson.arbor.api.Location to, double speed) { return EntityAi.moveTo(handle, to, speed); }
            @Override public boolean stopMoving() { return EntityAi.stopMoving(handle); }
            @Override public boolean moving() { return EntityAi.moving(handle); }
            @Override public boolean tameable() { return EntityAi.tameable(handle); }
            @Override public Optional<UUID> ownerId() { return EntityAi.ownerId(handle); }
            @Override public boolean setOwner(UUID owner) { return EntityAi.setOwner(handle, owner); }
            @Override public boolean sitting() { return EntityAi.sitting(handle); }
            @Override public boolean setSitting(boolean sitting) { return EntityAi.setSitting(handle, sitting); }
            private boolean isMob() {
                for (Class<?> c = handle.getClass(); c != null; c = c.getSuperclass()) {
                    if (c.getName().equals("net.minecraft.world.entity.Mob")) {
                        return true;
                    }
                }
                return false;
            }
            @Override public boolean equals(Object o) { return o instanceof EntityRef r && r.handle() == handle; }
            @Override public int hashCode() { return System.identityHashCode(handle); }
            @Override public String toString() { return ref.toString(); }
        };
    }

    private static void set(Object target, String name, Object... args) {
        callWith(target, name, args);
    }

    private static Object callWith(Object target, String name, Object... args) {
        try {
            return Reflect.call(target, name, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name + " is not available on this game version: " + e, e);
        }
    }

    /** Player death: subjects are the ServerPlayer and the DamageSource. */
    static PlayerDeath playerDeath(Object serverPlayer, Object source) {
        Object attacker = call(source, "getEntity");
        Player killer = attacker != null && GameAccess.isServerPlayer(attacker) ? player(attacker) : null;
        return new PlayerDeath(player(serverPlayer), GameAccess.deathMessage(serverPlayer),
                GameAccess.damageTypeId(source), Optional.ofNullable(killer));
    }

    /**
     * Respawn: subjects are the new ServerPlayer and the {@code Entity$RemovalReason} of the old one.
     * Only KILLED is a respawn after death; the End exit (CHANGED_DIMENSION) gives no event.
     */
    static Player respawn(Object newPlayer, Object reason) {
        return reason != null && "KILLED".equals(String.valueOf(call(reason, "name"))) ? player(newPlayer) : null;
    }

    /** Before damage: subjects are the entity and {@code Object[] {DamageSource, Float amount}}. */
    static DamageEvent beforeEntityDamage(Object entity, Object extra) {
        Object[] parts = (Object[]) extra;
        EntityRef ref = entity(entity);
        String type = GameAccess.damageTypeId(parts[0]);
        float amount = (Float) parts[1];
        Optional<EntityRef> attacker = Optional.ofNullable(entity(call(parts[0], "getEntity")));
        Optional<EntityRef> direct = Optional.ofNullable(entity(call(parts[0], "getDirectEntity")));
        return new DamageEvent() {
            @Override public Optional<EntityRef> attacker() { return attacker; }
            @Override public Optional<EntityRef> directAttacker() { return direct; }
            private volatile boolean cancelled;
            @Override public EntityRef entity() { return ref; }
            @Override public float amount() { return amount; }
            @Override public String damageType() { return type; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Entity load, unload and removal: subject is the Entity; null for a player (they have join and quit). */
    static EntityHandle entityLifecycle(Object entity, Object unused) {
        return GameAccess.isServerPlayer(entity) ? null : entityHandle(entity);
    }

    /** Non-player death: subjects are the LivingEntity and the DamageSource. Null for players. */
    static EntityDeath entityDeath(Object entity, Object source) {
        if (GameAccess.isServerPlayer(entity)) {
            return null;
        }
        Object killer = call(source, "getEntity");
        Player killerPlayer = killer != null && GameAccess.isServerPlayer(killer) ? player(killer) : null;
        return new EntityDeath(entity(entity), Optional.ofNullable(killerPlayer), GameAccess.damageTypeId(source));
    }

    /** Before item use: subjects are the ServerPlayer and the InteractionHand. */
    static ItemUseEvent beforeItemUse(Object serverPlayer, Object hand) {
        Player p = player(serverPlayer);
        ItemView item = GameAccess.itemView(GameAccess.itemInHand(serverPlayer, hand));
        String handName = String.valueOf(call(hand, "name"));
        return new ItemUseEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return p; }
            @Override public ItemView item() { return item; }
            @SuppressWarnings("removal") @Override public String hand() { return handName; }
            @Override public Hand handType() { return Hand.parse(handName); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Before an entity interaction: subjects are the player and {@code Object[] {Entity, InteractionHand}}. */
    static EntityInteractEvent beforeEntityInteract(Object player, Object extra) {
        Object[] parts = (Object[]) extra;
        Player p = player(player);
        EntityHandle target = entityHandle(parts[0]);
        ItemView item = GameAccess.itemView(GameAccess.itemInHand(player, parts[1]));
        String handName = String.valueOf(call(parts[1], "name"));
        return new EntityInteractEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return p; }
            @Override public EntityHandle target() { return target; }
            @SuppressWarnings("removal") @Override public String hand() { return handName; }
            @Override public Hand handType() { return Hand.parse(handName); }
            @Override public ItemView item() { return item; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /**
     * Before a block interaction: subjects are the ServerPlayer and {@code Object[] {Level,
     * InteractionHand, BlockHitResult}} (locals 2, 4 and 5 of {@code useItemOn}).
     */
    static BlockInteractEvent beforeBlockInteract(Object serverPlayer, Object extra) {
        Object[] parts = (Object[]) extra;
        Object level = parts[0];
        BlockPos pos = blockPos(parts[2]);
        Player p = player(serverPlayer);
        String handName = String.valueOf(call(parts[1], "name"));
        String dimension = GameAccess.dimension(level);
        String block = GameAccess.blockId(level, parts[2]);
        return new BlockInteractEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return p; }
            @Override public String blockId() { return block; }
            @Override public BlockPos pos() { return pos; }
            @Override public String dimension() { return dimension; }
            @SuppressWarnings("removal") @Override public String hand() { return handName; }
            @Override public Hand handType() { return Hand.parse(handName); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** The MenuProvider of the {@code openMenu} call in progress on this (the server) thread. */
    static final ThreadLocal<Object> OPENING = new ThreadLocal<>();

    private static String providerTitle(Object provider) {
        Object title = call(call(provider, "getDisplayName"), "getString");
        return title == null ? "" : title.toString();
    }

    /** A block entity is its own menu provider and has {@code getBlockPos()}; other providers give empty. */
    private static Optional<BlockPos> providerPos(Object provider) {
        return hasMethod(provider, "getBlockPos") ? Optional.of(blockPos(call(provider, "getBlockPos"))) : Optional.empty();
    }

    /** Before a menu opens: subjects are the ServerPlayer and the MenuProvider. Null (no event) for a null provider. */
    static ContainerOpenEvent beforeContainerOpen(Object serverPlayer, Object provider) {
        if (provider == null) {
            return null;
        }
        Player p = player(serverPlayer);
        String title = providerTitle(provider);
        Optional<BlockPos> pos = providerPos(provider);
        return new ContainerOpenEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return p; }
            @Override public String title() { return title; }
            @Override public Optional<BlockPos> pos() { return pos; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** After the screen packet: subjects are the ServerPlayer and the AbstractContainerMenu (provider from {@link #OPENING}). */
    static ContainerOpen containerOpen(Object serverPlayer, Object menu) {
        Object provider = OPENING.get();
        return new ContainerOpen(player(serverPlayer), GameAccess.menuTypeId(menu),
                provider == null ? "" : providerTitle(provider), provider == null ? Optional.empty() : providerPos(provider));
    }

    /** Entity interaction: subjects are the player and the target entity. */
    static EntityInteract entityInteract(Object player, Object target) {
        return new EntityInteract(player(player), entity(target));
    }

    /** {@code Player.getPlainTextName()} exists on 26.3; fall back to toString() if a version drops it. */
    static String playerName(Object handle) {
        Object name = call(handle, "getPlainTextName");
        return name != null ? name.toString() : String.valueOf(handle);
    }

    /** {@code BlockPos} (or a {@code BlockHitResult}, via {@code getBlockPos()}) to a plain position. */
    static BlockPos blockPos(Object handle) {
        Object pos = hasMethod(handle, "getBlockPos") ? call(handle, "getBlockPos") : handle;
        return new BlockPos(asInt(call(pos, "getX")), asInt(call(pos, "getY")), asInt(call(pos, "getZ")));
    }

    /** Block use: subjects are the ServerPlayer and the BlockHitResult. */
    static BlockEvent blockUse(Object serverPlayer, Object hitResult) {
        return blockEvent(serverPlayer, blockPos(hitResult));
    }

    /** Block break: subjects are the ServerPlayerGameMode (its {@code player} field) and the BlockPos. */
    static BlockEvent blockBreak(Object gameMode, Object pos) {
        return blockEvent(field(gameMode, "player"), blockPos(pos));
    }

    /** Chat: subjects are the ServerGamePacketListenerImpl (public {@code player}) and the PlayerChatMessage. */
    static ChatMessage chat(Object listener, Object message) {
        Player p = player(field(listener, "player"));
        Object text = call(message, "signedContent");
        String t = String.valueOf(text);
        return new ChatMessage() {
            @Override public Player player() { return p; }
            @Override public String text() { return t; }
        };
    }

    /**
     * Before a block is placed: subjects are the BlockItem and the BlockPlaceContext
     * ({@code UseOnContext.getPlayer()}, {@code BlockPlaceContext.getClickedPos()}: the position the
     * new block would go). Null (no event) for placements without a player, e.g. dispensers.
     */
    static CancellableBlockEvent beforeBlockPlace(Object blockItem, Object context) {
        Object player = call(context, "getPlayer");
        if (player == null) {
            return null;
        }
        BlockEvent e = blockEvent(player, blockPos(call(context, "getClickedPos")));
        return new CancellableBlockEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return e.player(); }
            @Override public BlockPos pos() { return e.pos(); }
            @Override public String dimension() { return e.dimension(); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Before a block break: same subjects as {@link #blockBreak}, plus a cancel flag. */
    static CancellableBlockEvent beforeBlockBreak(Object gameMode, Object pos) {
        BlockEvent e = blockBreak(gameMode, pos);
        return new CancellableBlockEvent() {
            private volatile boolean cancelled;
            @Override public Player player() { return e.player(); }
            @Override public BlockPos pos() { return e.pos(); }
            @Override public String dimension() { return e.dimension(); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Before a chat broadcast: same subjects as {@link #chat}, plus a cancel flag. */
    static CancellableChat beforeChat(Object listener, Object message) {
        ChatMessage m = chat(listener, message);
        return new CancellableChat() {
            private volatile boolean cancelled;
            @Override public Player player() { return m.player(); }
            @Override public String text() { return m.text(); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Chat formatting: the facade keeps the replacement the listeners set (null while unchanged). */
    static final class ChatFormat implements ChatFormatEvent {
        private final Player player;
        private final String original;
        private final Text initial;
        private volatile Text content;
        private volatile boolean changed;

        ChatFormat(Player player, String original, String current) {
            this.player = player;
            this.original = original;
            this.initial = Text.literal(current);
            this.content = initial;
        }

        @Override public Player player() { return player; }
        @Override public String original() { return original; }
        @Override public Text content() { return content; }
        @Override public void setContent(Text c) {
            if (c == null) return;
            content = c;
            changed = true;
        }
        boolean changed() { return changed; }
    }

    /** {@code args} = {packet listener, PlayerChatMessage, decorated Component}. */
    static ChatFormat chatFormat(Object[] args) {
        Player p = player(field(args[0], "player"));
        String original = String.valueOf(call(args[1], "signedContent"));
        return new ChatFormat(p, original, String.valueOf(call(args[2], "getString")));
    }

    /** Before an entity mounts another: subjects are the rider (this) and the vehicle. */
    static EntityMountEvent beforeMount(Object rider, Object vehicle) {
        EntityHandle r = entityHandle(rider);
        EntityHandle v = entityHandle(vehicle);
        return new EntityMountEvent() {
            private volatile boolean cancelled;
            @Override public EntityHandle rider() { return r; }
            @Override public EntityHandle vehicle() { return v; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Before two animals breed: subjects are the parent (this) and the partner. */
    static EntityBreedEvent beforeBreed(Object parent, Object partner) {
        EntityHandle a = entityHandle(parent);
        EntityHandle b = entityHandle(partner);
        return new EntityBreedEvent() {
            private volatile boolean cancelled;
            @Override public EntityHandle parent() { return a; }
            @Override public EntityHandle partner() { return b; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** After breeding: subjects are the parent and {@code Object[] {partner, child}}. */
    static EntityBreed entityBred(Object parent, Object extra) {
        Object[] parts = (Object[]) extra;
        return new EntityBreed(entityHandle(parent), entityHandle(parts[0]), entityHandle(parts[1]));
    }

    /** Ends the love mode of both parents of a cancelled breeding, so the breed goal does not retry every tick. */
    static void resetLove(Object parent, Object partner) {
        for (Object o : new Object[] {parent, partner}) {
            try {
                o.getClass().getMethod("resetLove").invoke(o);
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("could not reset love after a cancelled breeding: " + e);
            }
        }
    }

    /**
     * Reflection handles for the HUD, looked up once per extractor class (the hook runs every frame).
     * 26.3 names: {@code Hud.getFont()}, {@code Font.lineHeight}, {@code Font.width(String)},
     * {@code GuiGraphicsExtractor.text(Font, String, int x, int y, int color, boolean shadow)},
     * {@code fill(int, int, int, int, int)} (x0, y0, x1, y1, color), {@code guiWidth()}, {@code guiHeight()},
     * {@code pose()} (a JOML {@code Matrix3x2fStack}: {@code pushMatrix()}, {@code popMatrix()}, {@code scale(float, float)}).
     */
    private record HudMethods(Class<?> extractorClass, Method getFont, Method text, Method fill, Method width,
                              Method height, Method pose, Method blit) {
        static HudMethods of(Object hud, Object extractor) throws ReflectiveOperationException {
            Method text = null;
            for (Method m : extractor.getClass().getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (m.getName().equals("text") && p.length == 6 && p[1] == String.class && p[5] == boolean.class) {
                    text = m;
                }
            }
            if (text == null) {
                throw new NoSuchMethodException("text(Font, String, int, int, int, boolean)");
            }
            Class<?> e = extractor.getClass();
            Method blit = null; // only HudCanvas.image needs it; text drawing works without
            try {
                blit = e.getMethod("blit", Reflect.gameClass(extractor, "net.minecraft.resources.Identifier"),
                        int.class, int.class, int.class, int.class, float.class, float.class, float.class, float.class);
            } catch (ReflectiveOperationException | RuntimeException missing) {
                // left null
            }
            return new HudMethods(e, hud.getClass().getMethod("getFont"), text,
                    e.getMethod("fill", int.class, int.class, int.class, int.class, int.class),
                    e.getMethod("guiWidth"), e.getMethod("guiHeight"), e.getMethod("pose"), blit);
        }
    }

    private static volatile HudMethods hudMethods;

    /** HUD drawing: subjects are the Hud and the GuiGraphicsExtractor of this frame. */
    static HudCanvas hud(Object hud, Object extractor) {
        HudMethods m = hudMethods;
        try {
            if (m == null || m.extractorClass() != extractor.getClass()) {
                hudMethods = m = HudMethods.of(hud, extractor);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("HUD drawing unavailable on this game version: " + e, e);
        }
        HudMethods h = m;
        Object font = invoke(h.getFont(), hud);
        Object lh = field(font, "lineHeight");
        int lineHeight = lh instanceof Integer i ? i : 9;
        return new HudImageSink() {
            @Override public void drawTexture(Object id, int x, int y, int width, int height) {
                // GuiGraphicsExtractor.blit(Identifier, x0, y0, x1, y1, u0, u1, v0, v1)
                if (h.blit() == null) {
                    throw new IllegalStateException("HudCanvas.image is not available on this game version");
                }
                invoke(h.blit(), extractor, id, x, y, x + width, y + height, 0f, 1f, 0f, 1f);
            }
            @Override public int width() { return asInt(invoke(h.width(), extractor)); }
            @Override public int height() { return asInt(invoke(h.height(), extractor)); }
            @Override public int lineHeight() { return lineHeight; }
            @Override public int textWidth(String text) {
                try {
                    return asInt(font.getClass().getMethod("width", String.class).invoke(font, text));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Font.width failed: " + e, e);
                }
            }
            @Override public void text(String text, int x, int y, int color) {
                text(text, x, y, color, true, 1f);
            }
            @Override public void text(String text, int x, int y, int color, boolean shadow, float scale) {
                int argb = opaque(color);
                if (scale == 1f) {
                    invoke(h.text(), extractor, font, text, x, y, argb, shadow);
                    return;
                }
                if (!(scale > 0f) || scale > 16f) {
                    throw new IllegalArgumentException("text scale must be above 0 and at most 16: " + scale);
                }
                Object pose = invoke(h.pose(), extractor);
                scaled(pose, "pushMatrix");
                try {
                    scaled(pose, "scale", scale, scale);
                    invoke(h.text(), extractor, font, text, Math.round(x / scale), Math.round(y / scale), argb, shadow);
                } finally {
                    scaled(pose, "popMatrix");
                }
            }
            @Override public void fill(int x, int y, int width, int height, int color) {
                invoke(h.fill(), extractor, x, y, x + width, y + height, opaque(color));
            }
        };
    }

    private static int opaque(int color) {
        return (color >>> 24) == 0 ? color | 0xFF000000 : color;
    }

    private static void scaled(Object pose, String name, Object... args) {
        try {
            Reflect.call(pose, name, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("pose." + name + " failed: " + e, e);
        }
    }

    private static Object invoke(Method m, Object target, Object... args) {
        try {
            return m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(m.getName() + " failed: " + e.getCause(), e);
        }
    }

    private static BlockEvent blockEvent(Object serverPlayer, BlockPos pos) {
        Player p = player(serverPlayer);
        return new BlockEvent() {
            @Override public Player player() { return p; }
            @Override public BlockPos pos() { return pos; }
            @Override public String dimension() { return p.location().dimension(); }
        };
    }

    /**
     * An explosion before its blocks go: subjects are the ServerExplosion and the game's mutable list of
     * destroyed positions (edited in place, so removing or clearing it is the whole effect).
     */
    @SuppressWarnings("unchecked")
    static ExplosionEvent beforeExplosion(Object explosion, Object list) {
        List<Object> game = (List<Object>) list;
        Object level = call(explosion, "level");
        Object center = call(explosion, "center");
        Location at = new Location(GameAccess.dimension(level), asDouble(call(center, "x")),
                asDouble(call(center, "y")), asDouble(call(center, "z")), 0f, 0f);
        float radius = call(explosion, "radius") instanceof Float f ? f : 0f;
        Object src = call(explosion, "getDirectSourceEntity");
        Optional<EntityHandle> source = Optional.ofNullable(entityHandle(src));
        List<BlockPos> blocks = new AbstractList<>() {
            @Override public BlockPos get(int i) { return blockPos(game.get(i)); }
            @Override public int size() { return game.size(); }
            @Override public BlockPos remove(int i) { return blockPos(game.remove(i)); }
        };
        return new ExplosionEvent() {
            private volatile boolean cancelled;
            @Override public String dimension() { return at.dimension(); }
            @Override public Location center() { return at; }
            @Override public float radius() { return radius; }
            @Override public Optional<EntityHandle> source() { return source; }
            @Override public List<BlockPos> blocks() { return blocks; }
            @Override public void cancel() { cancelled = true; game.clear(); }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /**
     * A piston about to move: subjects are the PistonStructureResolver (it already resolved) and
     * {@code Object[] {Level, piston BlockPos, Direction}} (the arguments of {@code moveBlocks}).
     */
    @SuppressWarnings("unchecked")
    static PistonMoveEvent beforePistonMove(Object resolver, Object extra) {
        Object[] parts = (Object[]) extra;
        String dimension = GameAccess.dimension(parts[0]);
        BlockPos piston = blockPos(parts[1]);
        Object push = call(resolver, "getPushDirection");
        boolean extending = push != null && push.equals(parts[2]);
        String direction = String.valueOf(call(push, "getName"));
        List<BlockPos> moved = new ArrayList<>();
        for (Object o : (List<Object>) call(resolver, "getToPush")) {
            moved.add(blockPos(o));
        }
        List<BlockPos> destroyed = new ArrayList<>();
        for (Object o : (List<Object>) call(resolver, "getToDestroy")) {
            destroyed.add(blockPos(o));
        }
        return new PistonMoveEvent() {
            private volatile boolean cancelled;
            @Override public String dimension() { return dimension; }
            @Override public BlockPos pos() { return piston; }
            @Override public String direction() { return direction; }
            @Override public boolean extending() { return extending; }
            @Override public List<BlockPos> moved() { return moved; }
            @Override public List<BlockPos> destroyed() { return destroyed; }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    /** Fire about to ignite a neighbour: subjects are the FireBlock and {@code Object[] {level, target, fire pos}}. */
    static FireSpreadEvent beforeFireIgnite(Object fireBlock, Object extra) {
        Object[] parts = (Object[]) extra;
        return fireEvent(parts[0], parts[1], "ignite", blockPos(parts[2]));
    }

    /** Fire about to burn a block: subjects are the FireBlock and {@code Object[] {level, burning block pos}}. */
    static FireSpreadEvent beforeFireBurn(Object fireBlock, Object extra) {
        Object[] parts = (Object[]) extra;
        return fireEvent(parts[0], parts[1], "burn", null);
    }

    private static FireSpreadEvent fireEvent(Object level, Object gamePos, String kind, BlockPos from) {
        // gamePos can be the loop's reused mutable position: read everything now
        BlockPos pos = blockPos(gamePos);
        String dimension = GameAccess.dimension(level);
        String block = GameAccess.blockIdAt(level, gamePos);
        return new FireSpreadEvent() {
            private volatile boolean cancelled;
            @Override public String dimension() { return dimension; }
            @Override public BlockPos pos() { return pos; }
            @Override public String blockId() { return block; }
            @Override public String kind() { return kind; }
            @Override public Optional<BlockPos> from() { return Optional.ofNullable(from); }
            @Override public void cancel() { cancelled = true; }
            @Override public boolean isCancelled() { return cancelled; }
        };
    }

    private static double asDouble(Object o) {
        return o instanceof Double d ? d : 0;
    }

    private static boolean hasMethod(Object target, String name) {
        try {
            target.getClass().getMethod(name);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** Calls a public no-arg method; null if it is missing or fails. */
    static Object call(Object target, String name) {
        if (target == null) {
            return null;
        }
        try {
            Method m = target.getClass().getMethod(name);
            return m.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Reads a field declared on the class or a superclass; null if missing. */
    static Object field(Object target, String name) {
        for (Class<?> c = target == null ? null : target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                // try the superclass
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private static int asInt(Object o) {
        return o instanceof Integer i ? i : 0;
    }
}
