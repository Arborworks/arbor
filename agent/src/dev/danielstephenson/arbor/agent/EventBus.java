package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BlockEvent;
import dev.danielstephenson.arbor.api.BlockInteractEvent;
import dev.danielstephenson.arbor.api.BossBar;
import dev.danielstephenson.arbor.api.ScreenBuildContext;
import dev.danielstephenson.arbor.api.ScreenKind;
import dev.danielstephenson.arbor.api.ContainerOpen;
import dev.danielstephenson.arbor.api.ContainerOpenEvent;
import dev.danielstephenson.arbor.api.PlayerMove;
import dev.danielstephenson.arbor.api.Sidebar;
import dev.danielstephenson.arbor.api.Cancellable;
import dev.danielstephenson.arbor.api.CancellableBlockEvent;
import dev.danielstephenson.arbor.api.CancellableChat;
import dev.danielstephenson.arbor.api.ChatFormatEvent;
import dev.danielstephenson.arbor.api.ChatMessage;
import dev.danielstephenson.arbor.api.EntityBreed;
import dev.danielstephenson.arbor.api.EntityBreedEvent;
import dev.danielstephenson.arbor.api.EntityMountEvent;
import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.DamageEvent;
import dev.danielstephenson.arbor.api.EntityDeath;
import dev.danielstephenson.arbor.api.EntityHandle;
import dev.danielstephenson.arbor.api.EntityInteract;
import dev.danielstephenson.arbor.api.EntityInteractEvent;
import dev.danielstephenson.arbor.api.ExplosionEvent;
import dev.danielstephenson.arbor.api.FireSpreadEvent;
import dev.danielstephenson.arbor.api.PistonMoveEvent;
import dev.danielstephenson.arbor.api.HudCanvas;
import dev.danielstephenson.arbor.api.KeyBinding;
import dev.danielstephenson.arbor.api.ItemUseEvent;
import dev.danielstephenson.arbor.api.PlayerDeath;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Server;
import dev.danielstephenson.arbor.api.AdvancementEarned;
import dev.danielstephenson.arbor.api.ServerStats;
import dev.danielstephenson.arbor.api.WorldSaved;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Receives bridge events and fans them out to mod listeners. Each event has a converter from the
 * raw game subjects to an API facade; the facade is built once per event, only if someone listens.
 */
final class EventBus implements ArborBridge.Sink {

    private record Listener(String modId, Consumer<Object> callback) {}

    private final Map<String, List<Listener>> listeners = new ConcurrentHashMap<>();
    private final Map<String, BiFunction<Object, Object, Object>> converters = new ConcurrentHashMap<>();
    private final CommandRegistry commands;
    private final TickScheduler scheduler = new TickScheduler();
    /** The running MinecraftServer, captured from the first server event. */
    private volatile Object gameServer;
    /** The running Minecraft client, captured from client events. */
    private volatile Object gameClient;
    private volatile java.util.function.Supplier<List<String>> modList = List::of;
    private final Networking network = new Networking(() -> gameServer, () -> gameClient, () -> modList.get());
    private final GameHolograms holograms = new GameHolograms(() -> gameServer);
    private final GameEffects effects = new GameEffects(() -> gameServer);
    private final GameModels models = new GameModels(() -> gameServer);
    private final GameMapImages mapImages = new GameMapImages(() -> gameServer);
    private final Server server = new LiveServer(null);
    private final Map<String, Server> modServers = new java.util.concurrent.ConcurrentHashMap<>();
    private final GameBossBars bossBars = new GameBossBars(() -> gameServer);
    private final GameSidebar sidebar = new GameSidebar(() -> gameServer);
    private final PlayerMoves moves = new PlayerMoves();
    private boolean moveCheckFailed;
    private volatile long serverTicks;
    private volatile boolean stopping;
    private volatile long startedNanos;
    private volatile long clientTicks;
    private volatile boolean inWorld;
    private final ClientKeys keys = new ClientKeys();
    private final ClientAccess client = new ClientAccess(() -> clientTicks, new ClientScreens());
    private final ClientServerScreens serverScreens = new ClientServerScreens(client, network);
    { network.onUiMessage(serverScreens::receive); }
    private final ClientScreens screens = client.screens();
    private final HudTextures hudTextures = new HudTextures(client::minecraft);
    { ModFailures.onFailed(hudTextures::releaseModLater); }
    private final ModRegistry modRegistry = new ModRegistry();
    private final RegisteredItems registeredItems = new RegisteredItems();
    private final ItemStandIns standIns = new ItemStandIns(registeredItems);
    private final RegisteredBlocks registeredBlocks = new RegisteredBlocks();
    private final RecipePacks recipePacks = new RecipePacks();
    private final ScreenHooks screenHooks = new ScreenHooks(client);
    private final WorldModSetNotices worldModSets = new WorldModSetNotices(() -> modRegistry.modsDir());
    private final TreeTheme theme = TreeTheme.shared();
    private final TitleDecor titleDecor = new TitleDecor(theme, () -> modRegistry.mods().size());
    private final ModsMenu modsMenu = new ModsMenu(modRegistry, client, network::serverMods, network::serverHasArbor, theme, network::modSync);

    /** The mod set sync of this side (docs/mod-set-sync.md). */
    void modSync(ModSync sync) {
        network.modSync(sync);
    }

    ModSync modSync() {
        return network.modSync();
    }

    Networking network() {
        return network;
    }

    EventBus(CommandRegistry commands) {
        this.commands = commands;
        network.onServerHello(modsMenu::serverJoined);
        network.onServerModSet((message, diff) -> {
            if (!diff.matches() && !"allow".equals(message.policy())) {
                try { // a short chat line: how to fix it, in the player's own words
                    client.client(gameClient).showMessage("\u00a7e[Arbor] This server's mods differ from yours (" + diff.summary()
                            + "). Open Mods and choose Match the server's mods.");
                } catch (RuntimeException e) {
                    ModLoader.log("modsync: could not show the chat hint: " + e);
                }
            }
        });
        converters.put(HookPoint.SERVER_STARTED, (a, b) -> server);
        converters.put(HookPoint.SERVER_TICK, (a, b) -> server);
        converters.put(HookPoint.SERVER_STOPPING, (a, b) -> server);
        converters.put(HookPoint.PLAYER_JOINED, (a, b) -> Facades.player(a));
        converters.put(HookPoint.PLAYER_LEFT, (a, b) -> Facades.player(a));
        converters.put(HookPoint.BEFORE_BLOCK_PLACE, Facades::beforeBlockPlace);
        converters.put(HookPoint.BLOCK_USE, Facades::blockUse);
        converters.put(HookPoint.BLOCK_BREAK, Facades::blockBreak);
        converters.put(HookPoint.CHAT_MESSAGE, Facades::chat);
        converters.put(HookPoint.BEFORE_BLOCK_BREAK, Facades::beforeBlockBreak);
        converters.put(HookPoint.BEFORE_CHAT, Facades::beforeChat);
        converters.put(HookPoint.PLAYER_DEATH, Facades::playerDeath);
        converters.put(HookPoint.PLAYER_RESPAWN, Facades::respawn);
        converters.put(HookPoint.BEFORE_ENTITY_DAMAGE, Facades::beforeEntityDamage);
        converters.put(HookPoint.ENTITY_DEATH, Facades::entityDeath);
        converters.put(HookPoint.ENTITY_LOAD, Facades::entityLifecycle);
        converters.put(HookPoint.ENTITY_UNLOAD, Facades::entityLifecycle);
        converters.put(HookPoint.ENTITY_REMOVE, Facades::entityLifecycle);
        converters.put(HookPoint.BEFORE_ITEM_USE, Facades::beforeItemUse);
        converters.put(HookPoint.ENTITY_INTERACT, Facades::entityInteract);
        converters.put(HookPoint.BEFORE_ENTITY_INTERACT, Facades::beforeEntityInteract);
        converters.put(HookPoint.BEFORE_BLOCK_INTERACT, Facades::beforeBlockInteract);
        converters.put(HookPoint.CHAT_FORMAT, (a, b) -> Facades.chatFormat((Object[]) a));
        converters.put(HookPoint.BEFORE_MOUNT, Facades::beforeMount);
        converters.put(HookPoint.BEFORE_BREED, Facades::beforeBreed);
        converters.put(HookPoint.ENTITY_BRED, Facades::entityBred);
        converters.put(HookPoint.BEFORE_EXPLOSION, Facades::beforeExplosion);
        converters.put(HookPoint.BEFORE_PISTON_MOVE, Facades::beforePistonMove);
        converters.put(HookPoint.BEFORE_FIRE_IGNITE, Facades::beforeFireIgnite);
        converters.put(HookPoint.BEFORE_FIRE_BURN, Facades::beforeFireBurn);
        converters.put(HookPoint.PLAYER_MOVED, (a, b) -> b);
        converters.put(HookPoint.BEFORE_CONTAINER_OPEN, Facades::beforeContainerOpen);
        converters.put(HookPoint.CONTAINER_OPEN, Facades::containerOpen);
        converters.put(HookPoint.WORLD_SAVED, (a, b) -> new WorldSaved(stopping));
        converters.put(HookPoint.ADVANCEMENT, ServerReach::advancement);
        converters.put(HookPoint.SERVER_EMPTY, (a, b) -> server);
        converters.put(HookPoint.HUD_TEXT, Facades::hud);
        converters.put(HookPoint.SCREEN_DRAW, (a, b) -> screens.screenCanvas(a, b));
        converters.put(HookPoint.CLIENT_STARTED, (a, b) -> client.client(a));
        converters.put(HookPoint.TITLE_SCREEN, (a, b) -> client.client(a));
        converters.put(HookPoint.CLIENT_TICK, (a, b) -> client.client(a));
        converters.put(HookPoint.CLIENT_STOPPING, (a, b) -> client.client(a));
        converters.put(HookPoint.JOIN_WORLD, (a, b) -> client.client(gameClient));
        converters.put(HookPoint.LEAVE_WORLD, (a, b) -> client.client(a));
        converters.put(HookPoint.CHAT_RECEIVED, (a, b) -> chatText(b));
        client.modsScreen(modsMenu::screen);
        client.policies(network::serverPolicy);
        network.registry(this::registryIds, scheduler.forMod("arbor"));
    }

    /** What a client must share with the server: the registered item ids, then {@code block <id>} per block. */
    private List<String> registryIds() {
        List<String> all = new java.util.ArrayList<>(registeredItems.ids());
        registeredBlocks.ids().forEach(id -> all.add("block " + id));
        return all;
    }

    /** Blocks mods register for real (EXPERIMENTAL); opened by the {@code registries_open} hook after the items. */
    RegisteredBlocks registeredBlocks() {
        return registeredBlocks;
    }

    /** Mod recipes (A7); added to the server's data packs by the {@code packs_discovered} hook. */
    RecipePacks recipePacks() {
        return recipePacks;
    }

    /** Items mods register for real (design A1); opened by the {@code registries_open} hook. */
    RegisteredItems registeredItems() {
        return registeredItems;
    }

    /** The server {@link Events} view a single mod registers through. */
    Events events(String modId) {
        return new Events() {
            @Override public void onServerStarted(Consumer<Server> l) { add(HookPoint.SERVER_STARTED, modId, l); }
            @Override public void onTick(Consumer<Server> l) { add(HookPoint.SERVER_TICK, modId, l); }
            @Override public void onPlayerJoin(Consumer<Player> l) { add(HookPoint.PLAYER_JOINED, modId, l); }
            @Override public void onServerStopping(Consumer<Server> l) { add(HookPoint.SERVER_STOPPING, modId, l); }
            @Override public void onPlayerLeave(Consumer<Player> l) { add(HookPoint.PLAYER_LEFT, modId, l); }
            @Override public void onBeforeBlockPlace(Consumer<CancellableBlockEvent> l) {
                add(HookPoint.BEFORE_BLOCK_PLACE, modId, l);
            }
            @Override public void onBlockUse(Consumer<BlockEvent> l) { add(HookPoint.BLOCK_USE, modId, l); }
            @Override public void onBlockBreak(Consumer<BlockEvent> l) { add(HookPoint.BLOCK_BREAK, modId, l); }
            @Override public void onChat(Consumer<ChatMessage> l) { add(HookPoint.CHAT_MESSAGE, modId, l); }
            @Override public void onBeforeBlockBreak(Consumer<CancellableBlockEvent> l) {
                add(HookPoint.BEFORE_BLOCK_BREAK, modId, l);
            }
            @Override public void onBeforeChat(Consumer<CancellableChat> l) { add(HookPoint.BEFORE_CHAT, modId, l); }
            @Override public void onPlayerDeath(Consumer<PlayerDeath> l) { add(HookPoint.PLAYER_DEATH, modId, l); }
            @Override public void onPlayerRespawn(Consumer<Player> l) { add(HookPoint.PLAYER_RESPAWN, modId, l); }
            @Override public void onBeforeEntityDamage(Consumer<DamageEvent> l) {
                add(HookPoint.BEFORE_ENTITY_DAMAGE, modId, l);
            }
            @Override public void onEntityDeath(Consumer<EntityDeath> l) { add(HookPoint.ENTITY_DEATH, modId, l); }
            @Override public void onEntityLoad(Consumer<EntityHandle> l) { add(HookPoint.ENTITY_LOAD, modId, l); }
            @Override public void onEntityUnload(Consumer<EntityHandle> l) { add(HookPoint.ENTITY_UNLOAD, modId, l); }
            @Override public void onEntityRemove(Consumer<EntityHandle> l) { add(HookPoint.ENTITY_REMOVE, modId, l); }
            @Override public void onBeforeItemUse(Consumer<ItemUseEvent> l) { add(HookPoint.BEFORE_ITEM_USE, modId, l); }
            @Override public void onEntityInteract(Consumer<EntityInteract> l) { add(HookPoint.ENTITY_INTERACT, modId, l); }
            @Override public void onBeforeEntityInteract(Consumer<EntityInteractEvent> l) {
                add(HookPoint.BEFORE_ENTITY_INTERACT, modId, l);
            }
            @Override public void onBeforeBlockInteract(Consumer<BlockInteractEvent> l) {
                add(HookPoint.BEFORE_BLOCK_INTERACT, modId, l);
            }
            @Override public void onChatFormat(Consumer<ChatFormatEvent> l) { add(HookPoint.CHAT_FORMAT, modId, l); }
            @Override public void onBeforeMount(Consumer<EntityMountEvent> l) { add(HookPoint.BEFORE_MOUNT, modId, l); }
            @Override public void onBeforeEntityBreed(Consumer<EntityBreedEvent> l) {
                add(HookPoint.BEFORE_BREED, modId, l);
            }
            @Override public void onEntityBreed(Consumer<EntityBreed> l) { add(HookPoint.ENTITY_BRED, modId, l); }
            @Override public void onBeforeExplosion(Consumer<ExplosionEvent> l) { add(HookPoint.BEFORE_EXPLOSION, modId, l); }
            @Override public void onBeforePistonMove(Consumer<PistonMoveEvent> l) { add(HookPoint.BEFORE_PISTON_MOVE, modId, l); }
            @Override public void onBeforeFireSpread(Consumer<FireSpreadEvent> l) {
                add(HookPoint.BEFORE_FIRE_IGNITE, modId, l);
                add(HookPoint.BEFORE_FIRE_BURN, modId, l);
            }
            @Override public void onPlayerMove(Consumer<PlayerMove> l) { add(HookPoint.PLAYER_MOVED, modId, l); }
            @Override public void onBeforeContainerOpen(Consumer<ContainerOpenEvent> l) {
                add(HookPoint.BEFORE_CONTAINER_OPEN, modId, l);
            }
            @Override public void onContainerOpen(Consumer<ContainerOpen> l) { add(HookPoint.CONTAINER_OPEN, modId, l); }
            @Override public void onWorldSaved(Consumer<WorldSaved> l) { add(HookPoint.WORLD_SAVED, modId, l); }
            @Override public void onAdvancement(Consumer<AdvancementEarned> l) { add(HookPoint.ADVANCEMENT, modId, l); }
            @Override public void onServerEmpty(Consumer<Server> l) { add(HookPoint.SERVER_EMPTY, modId, l); }
        };
    }

    /** The {@link ClientEvents} view a single mod registers through. */
    ClientEvents clientEvents(String modId) {
        return new ClientEvents() {
            @Override public void onClientStarted(Consumer<Client> l) { add(HookPoint.CLIENT_STARTED, modId, l); }
            @Override public void onTitleScreen(Consumer<Client> l) { add(HookPoint.TITLE_SCREEN, modId, l); }
            @Override public void onClientTick(Consumer<Client> l) { add(HookPoint.CLIENT_TICK, modId, l); }
            @Override public void onClientStopping(Consumer<Client> l) { add(HookPoint.CLIENT_STOPPING, modId, l); }
            @Override public void onHudText(Consumer<HudCanvas> l) { add(HookPoint.HUD_TEXT, modId, l); }
            @Override public void onScreenDraw(Consumer<dev.danielstephenson.arbor.api.UiCanvas> l) { add(HookPoint.SCREEN_DRAW, modId, l); }
            @Override public void onChatReceived(Consumer<String> l) { add(HookPoint.CHAT_RECEIVED, modId, l); }
            @Override public void onScreenOpened(Consumer<String> l) { add(SCREEN_OPENED, modId, l); }
            @Override public void onScreenClosed(Consumer<String> l) { add(SCREEN_CLOSED, modId, l); }
            @Override public void onDimensionChanged(Consumer<String> l) { add(HookPoint.DIMENSION_CHANGE, modId, l); }
            @Override public void onPlayerListJoin(Consumer<String> l) { add(HookPoint.PLAYER_LIST_ADD, modId, l); }
            @Override public void onPlayerListLeave(Consumer<String> l) { add(HookPoint.PLAYER_LIST_REMOVE, modId, l); }
            @Override public void onWorldDraw(Consumer<dev.danielstephenson.arbor.api.WorldCanvas> l) { add(HookPoint.WORLD_DRAW, modId, l); }
            @Override public void onJoinWorld(Consumer<Client> l) { add(HookPoint.JOIN_WORLD, modId, l); }
            @Override public void onLeaveWorld(Consumer<Client> l) { add(HookPoint.LEAVE_WORLD, modId, l); }
            @Override public void onScreenBuilt(ScreenKind kind, Consumer<ScreenBuildContext> l) {
                add(ScreenHooks.listenerKey(kind), modId, l);
            }
            @Override public void registerConfigScreen(java.util.function.Supplier<dev.danielstephenson.arbor.api.ModScreen> s) {
                modRegistry.setConfigScreen(modId, s);
            }
            @Override public KeyBinding registerKey(String id, String label, String defaultKey, String category,
                                                    Consumer<Client> onPressed) {
                return keys.register(modId, id, label, defaultKey, 0, category, onPressed);
            }
            @Override public KeyBinding registerKey(String id, String label, int keyCode, String category,
                                                    Consumer<Client> onPressed) {
                return keys.register(modId, id, label, null, keyCode, category, onPressed);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private <T> void add(String event, String modId, Consumer<T> listener) {
        listeners.computeIfAbsent(event, e -> new CopyOnWriteArrayList<>())
                .add(new Listener(modId, (Consumer<Object>) listener));
    }

    @Override
    public void accept(String event, Object a, Object b) {
        dispatch(event, a, b);
    }

    /** Value events: stack codec wrappers and the stand-in constructor rewrite (see {@link ItemStandIns}). */
    @Override
    @SuppressWarnings("unchecked")
    public Object transform(String event, Object a, Object b) {
        switch (event) {
            case HookPoint.ITEM_CODEC_HOLDER -> {
                return standIns.wrapHolder((java.util.function.Function<Object, Object>) a);
            }
            case HookPoint.ITEM_CODEC_PATCH -> {
                return standIns.wrapPatch((java.util.function.Function<Object, Object>) a);
            }
            case HookPoint.ITEM_CODEC_DECODE -> {
                standIns.decode((Object[]) a);
                return null;
            }
            case HookPoint.CHAT_FORMAT -> {
                // args = {packet listener, PlayerChatMessage, decorated Component}; only the Component is replaced
                Object[] args = (Object[]) a;
                if (dispatch(event, args, null) instanceof Facades.ChatFormat f && f.changed()) {
                    args[2] = GameText.component(args[0], f.content());
                }
                return null;
            }
            default -> {
                return null;
            }
        }
    }

    /** Cancellable events: every listener runs; true if any of them cancelled (even one that then threw). */
    @Override
    public boolean cancelled(String event, Object a, Object b) {
        if (event.equals(HookPoint.BEFORE_CONFIG_FINISH)) {
            return network.refuseAtLogin(a);
        }
        if (event.equals(HookPoint.CUSTOM_CLICK)) {
            return GameDialogs.clicked(a, b);
        }
        boolean cancelled = dispatch(event, a, b) instanceof Cancellable c && c.isCancelled();
        if (cancelled && event.equals(HookPoint.BEFORE_BREED)) {
            Facades.resetLove(a, b);
        }
        return cancelled;
    }

    /** Called with the uuid of every non-player entity removed for good, after the mods' listeners ran. */
    private volatile java.util.function.Consumer<UUID> entityRemoved = id -> { };

    void onEntityRemoved(java.util.function.Consumer<UUID> cleanup) {
        entityRemoved = cleanup;
    }

    // Client-side events derived from the game's own calls (see HookPoint).
    static final String SCREEN_OPENED = "screen_opened";
    static final String SCREEN_CLOSED = "screen_closed";
    /** The most players the name map remembers for the tab-list events. */
    private static final int MAX_PLAYER_NAMES = 4096;
    private final java.util.Map<Object, String> playerNames = new java.util.HashMap<>();
    private final java.util.Map<String, CanvasBudget> worldBudgets = new java.util.HashMap<>();
    private volatile String lastDimension;
    private boolean worldDrawFailed;

    /** Runs every listener of {@code event} with {@code value}; one that throws is reported and skipped. */
    private void fanOut(String event, Object value) {
        for (Listener l : listeners.getOrDefault(event, List.of())) {
            try {
                l.callback().accept(value);
            } catch (Throwable t) {
                ModFailures.report(l.modId(), event, t);
            }
        }
    }

    private static String chatText(Object component) {
        if (component == null) {
            return null;
        }
        return GameAccess.unchecked("Component.getString", () -> (String) Reflect.call(component, "getString"));
    }

    private String currentDimension() {
        Object mc = gameClient;
        if (mc == null) {
            return null;
        }
        Object level = Facades.field(mc, "level");
        return level == null ? null : GameAccess.dimension(level);
    }

    /** {@code Gui.setScreen(next)}: the old screen is still {@code gui.screen()}. */
    private void screenChanged(Object gui, Object next) {
        Object old = GameAccess.unchecked("Gui.screen", () -> Reflect.call(gui, "screen"));
        if (old == next) {
            return;
        }
        if (old != null) {
            fanOut(SCREEN_CLOSED, old.getClass().getSimpleName());
        }
        if (next != null) {
            fanOut(SCREEN_OPENED, next.getClass().getSimpleName());
        }
    }

    /** The packet's new entries (ADD_PLAYER): remember uuid and name, tell the listeners. */
    private void playerListAdd(Object packet) {
        GameAccess.unchecked("ClientboundPlayerInfoUpdatePacket.newEntries", () -> {
            for (Object entry : (Iterable<?>) Reflect.call(packet, "newEntries")) {
                String name = (String) Reflect.call(Reflect.call(entry, "profile"), "name");
                if (playerNames.size() < MAX_PLAYER_NAMES) {
                    playerNames.put(Reflect.call(entry, "profileId"), name);
                }
                fanOut(HookPoint.PLAYER_LIST_ADD, name);
            }
            return null;
        });
    }

    /** The packet's profile ids: the names come from the map filled by {@link #playerListAdd}. */
    private void playerListRemove(Object packet) {
        GameAccess.unchecked("ClientboundPlayerInfoRemovePacket.profileIds", () -> {
            for (Object id : (Iterable<?>) Reflect.call(packet, "profileIds")) {
                String name = playerNames.remove(id);
                fanOut(HookPoint.PLAYER_LIST_REMOVE, name == null ? "" : name);
            }
            return null;
        });
    }

    /**
     * {@code world_draw}: opens the world renderer's per-frame gizmo collection, lets each mod draw on its own budget
     * and closes it. Skipped when no mod listens or the server set the policy {@code worlddraw} to {@code off}.
     */
    private void worldDraw(Object levelRenderer) {
        List<Listener> ls = listeners.get(HookPoint.WORLD_DRAW);
        if (ls == null || ls.isEmpty() || gameClient == null
                || network.serverPolicy(dev.danielstephenson.arbor.api.WorldCanvas.POLICY_KEY).filter("off"::equals).isPresent()) {
            return;
        }
        AutoCloseable frame = null;
        try {
            frame = GameAccess.unchecked("LevelRenderer.collectPerFrameRenderThreadGizmos",
                    () -> (AutoCloseable) Reflect.call(levelRenderer, "collectPerFrameRenderThreadGizmos"));
            for (Listener l : ls) {
                CanvasBudget budget = worldBudgets.computeIfAbsent(l.modId(), id -> new CanvasBudget(
                        dev.danielstephenson.arbor.api.WorldCanvas.MAX_SHAPES, "world drawing of " + id, System.err::println));
                budget.newFrame();
                GameWorldCanvas canvas = new GameWorldCanvas(gameClient, budget);
                try {
                    l.callback().accept(canvas);
                } catch (Throwable t) {
                    ModFailures.report(l.modId(), HookPoint.WORLD_DRAW, t);
                } finally {
                    canvas.close();
                }
            }
        } catch (Throwable t) {
            if (!worldDrawFailed) {
                worldDrawFailed = true;
                System.err.println("[arbor] world drawing failed (not repeated): " + t);
            }
        } finally {
            if (frame != null) {
                try {
                    frame.close();
                } catch (Throwable t) {
                    System.err.println("[arbor] closing the world gizmo collection failed: " + t);
                }
            }
        }
    }

    /** Runs the listeners; returns the facade they saw, or null if nobody listened. */
    private Object dispatch(String event, Object a, Object b) {
        if (!event.equals(HookPoint.ENTITY_REMOVE)) {
            return dispatchEvent(event, a, b);
        }
        try {
            return dispatchEvent(event, a, b);
        } finally {
            if (!GameAccess.isServerPlayer(a)) {
                try {
                    entityRemoved.accept(GameAccess.uuid(a));
                } catch (RuntimeException e) {
                    System.err.println("[arbor] entity data cleanup failed: " + e);
                }
            }
        }
    }

    private Object dispatchEvent(String event, Object a, Object b) {
        switch (event) {
            case HookPoint.SERVER_STARTED -> {
                gameServer = WorldAccess.server = a;
                startedNanos = System.nanoTime();
                removeStaleSidebar();   // before the mods' listeners, so one may show its own sidebar at once
                worldModSets.serverStarted();
            }
            case HookPoint.WORLD_SAVED -> gameServer = WorldAccess.server = a;
            case HookPoint.SERVER_STOPPING -> {
                gameServer = WorldAccess.server = a;
                stopping = true;
                clearSidebar();
                hologramsStopping();
                modelsRun(models::removeAll, "on stop");
            }
            case HookPoint.SERVER_TICK -> {
                gameServer = WorldAccess.server = a;
                serverTicks++;
                scheduler.tick();
                checkMoves(a);
                hologramsTick();
                modelsRun(() -> models.tick(serverTicks), "check");
            }
            case HookPoint.CLIENT_STARTED, HookPoint.CLIENT_STOPPING -> {
                gameClient = a;
                client.capture(a, false);
                if (event == HookPoint.CLIENT_STARTED && network.modSync() != null) {
                    network.modSync().confirmApplied(); // the game got this far with the new mod set
                }
            }
            case HookPoint.CLIENT_TICK -> {
                gameClient = a;
                clientTicks++;
                client.capture(a, true);
                if (keys.any()) {
                    keys.poll(client.client(a));
                }
                serverScreens.tick();
            }
            case HookPoint.TITLE_SCREEN -> {
                network.clientDisconnected();
                serverScreens.disconnected();
                GameCanvas.clearCaches();
                hudTextures.releaseAll();
            }
            case HookPoint.TITLE_SCREEN_BUILT -> {
                screenBuilt(a, ScreenKind.TITLE);
                return null;
            }
            case HookPoint.PACK_REPOSITORY_BUILT -> {
                theme.repositoryBuilt(a);
                return null;
            }
            case HookPoint.TITLE_BACKDROP -> {
                titleDecor.drawLeaves(a, b);
                return null;
            }
            case HookPoint.TITLE_DRAWN -> {
                titleDecor.drawVersion(a, b);
                return null;
            }
            case HookPoint.PAUSE_SCREEN_BUILT -> {
                screenBuilt(a, ScreenKind.PAUSE);
                return null;
            }
            case HookPoint.OPTIONS_SCREEN_BUILT -> {
                screenBuilt(a, ScreenKind.OPTIONS);
                return null;
            }
            case HookPoint.JOIN_WORLD -> {
                if (gameClient == null) {
                    return null;
                }
                inWorld = true;
                worldModSets.clientJoined(client.minecraft(), client);
                playerNames.clear();
                lastDimension = currentDimension();
            }
            case HookPoint.SCREEN_CHANGED -> {
                screenChanged(a, b);
                return null;
            }
            case HookPoint.DIMENSION_CHANGE -> {
                String dimension = currentDimension();
                if (dimension != null && lastDimension != null && !dimension.equals(lastDimension)) {
                    fanOut(HookPoint.DIMENSION_CHANGE, dimension);
                }
                lastDimension = dimension;
                return null;
            }
            case HookPoint.PLAYER_LIST_ADD -> {
                playerListAdd(b);
                return null;
            }
            case HookPoint.PLAYER_LIST_REMOVE -> {
                playerListRemove(b);
                return null;
            }
            case HookPoint.WORLD_DRAW -> {
                worldDraw(a);
                return null;
            }
            case HookPoint.LEAVE_WORLD -> {
                if (!inWorld) {
                    return null; // disconnect() also runs without a world (a cancelled connection attempt)
                }
                inWorld = false;
                playerNames.clear();
                lastDimension = null;
                gameClient = a;
                client.capture(a, false);
                network.clientDisconnected();
                serverScreens.disconnected();
                hudTextures.releaseAll();
            }
            case HookPoint.PLAYER_JOINED -> {
                network.playerJoined(a);
                hologramsJoined(a);
                modelsRun(() -> models.refreshPlayer(a), "on join");
                worldModSets.playerJoined(Facades.player(a));
            }
            case HookPoint.CONFIG_STARTED -> {
                network.configStarted(a);
                return null;
            }
            case HookPoint.PLAYER_LEFT -> {
                network.playerLeft(a);
                GameDialogs.playerLeft(GameAccess.uuid(a));
                playerGone(a);
                checkEmpty();
            }
            case HookPoint.PLAYER_RESPAWN -> respawned(a, b);
            case HookPoint.BEFORE_CONTAINER_OPEN -> Facades.OPENING.set(b);
            case HookPoint.PAYLOAD_DECODED, HookPoint.PAYLOAD_ENCODE, HookPoint.PAYLOAD_TO_SERVER, HookPoint.PAYLOAD_TO_CLIENT -> {
                network(event, a, b);
                return null;
            }
            case HookPoint.CLIENT_OPTIONS -> {
                keys.install(a);
                return null;
            }
            case HookPoint.CLIENT_LANGUAGE -> {
                keys.patchLanguage(a);
                registeredItems.patchLanguage(a, registeredBlocks::patchLanguage);
                return null;
            }
            case HookPoint.SCREEN_INIT -> {
                screens.init(a);
                return null;
            }
            case HookPoint.SCREEN_REMOVED -> {
                screens.removed(a);
                return null;
            }
            case HookPoint.SCREEN_DRAW -> screens.draw(a, b); // then the onScreenDraw listeners below
            case HookPoint.REGISTRIES_OPEN -> {
                if (a instanceof Class<?> registries) {
                    if (registries.getSimpleName().equals("BuiltinRegistryBuilder")) { // 26.4: freeze() moved there
                        try {
                            registries = Class.forName("net.minecraft.core.registries.BuiltInRegistries", false,
                                    registries.getClassLoader());
                        } catch (ClassNotFoundException x) {
                            ModLoader.log("registries_open: BuiltInRegistries not found: " + x);
                            return null;
                        }
                    }
                    registeredItems.open(registries);
                    registeredBlocks.open(registries);
                }
                return null;
            }
            case HookPoint.COMMANDS_CREATED -> {
                commands.install(a);
                return null;
            }
            case HookPoint.PACKS_DISCOVERED -> {
                recipePacks.discovered(a, b);
                return null;
            }
            default -> { }
        }
        BiFunction<Object, Object, Object> convert = converters.get(event);
        if (convert == null) {
            System.err.println("[arbor] unknown event " + event);
            return null;
        }
        List<Listener> ls = listeners.get(event);
        if (ls == null || ls.isEmpty()) {
            return null;
        }
        Object value = convert.apply(a, b);
        if (value == null) {
            return null; // nothing to report (e.g. a placement without a player)
        }
        HudStack hudStack = value instanceof HudCanvas ? new HudStack() : null; // one per frame
        if (hudStack != null) {
            hudTextures.drain();
        }
        for (Listener l : ls) {
            try {
                l.callback().accept(hudStack == null ? value : new StackedHud((HudCanvas) value, hudStack, l.modId(), hudTextures));
            } catch (Throwable t) {
                ModFailures.report(l.modId(), event, t);
            } finally {
                if (value instanceof GameCanvas canvas) {
                    canvas.finish(); // one listener's open pushes must not leak into the next
                }
            }
        }
        if (value instanceof PlayerDeath death) {
            dropExtra(death);
        }
        return value;
    }

    /** The drops listeners added with {@link PlayerDeath#addDrop}, spawned where the player died. */
    private static void dropExtra(PlayerDeath death) {
        for (PlayerDeath.Drop d : death.drops()) {
            try {
                death.player().dropItem(d.item(), d.count());
            } catch (RuntimeException e) {
                System.err.println("[arbor] could not drop " + d.count() + " x " + d.item().id() + " on death: " + e);
            }
        }
    }

    /**
     * A vanilla screen finished its {@code init()}: Arbor's Mods button first (title and pause screens), then every
     * mod's listener for this kind (a listener that throws is reported and skipped), then the rectangle log.
     */
    private void screenBuilt(Object screen, ScreenKind kind) {
        ScreenHooks.Build build = screenHooks.begin(screen, kind);
        if (kind != ScreenKind.OPTIONS) {
            modsMenu.addButton(build, kind == ScreenKind.PAUSE);
        }
        for (Listener l : listeners.getOrDefault(ScreenHooks.listenerKey(kind), List.of())) {
            try {
                l.callback().accept(build);
            } catch (Throwable t) {
                ModFailures.report(l.modId(), ScreenHooks.listenerKey(kind), t);
            }
        }
        build.finish();
    }

    /** The player leaving is still in the list now; one tick later the list says whether anybody is left. */
    private void checkEmpty() {
        List<Listener> ls = listeners.get(HookPoint.SERVER_EMPTY);
        Object s = gameServer;
        if (ls == null || ls.isEmpty() || s == null || stopping) {
            return;
        }
        try {
            if (GameAccess.players(s).size() > 1) {
                return;
            }
            scheduler.forMod("arbor").runLater(1, () -> {
                if (!stopping && GameAccess.players(s).isEmpty()) {
                    dispatch(HookPoint.SERVER_EMPTY, s, null);
                }
            });
        } catch (RuntimeException e) {
            System.err.println("[arbor] empty-server check failed: " + e);
        }
    }

    /** A sidebar objective left by a run that did not stop cleanly goes at start. */
    private void removeStaleSidebar() {
        try {
            if (sidebar.removeStale()) {
                System.out.println("[arbor] removed the sidebar objective " + GameSidebar.OBJECTIVE
                        + " left in the world by a run that did not stop cleanly");
            }
        } catch (RuntimeException e) {
            System.err.println("[arbor] could not check for a stale sidebar: " + e);
        }
    }

    /** The sidebar objective must not be saved with the world. */
    private void clearSidebar() {
        try {
            sidebar.clear();
        } catch (RuntimeException e) {
            System.err.println("[arbor] could not clear the sidebar: " + e);
        }
    }

    /** Position checks for player_move listeners (every few ticks; nothing runs when nobody listens). */
    private void checkMoves(Object gameServer) {
        List<Listener> ls = listeners.get(HookPoint.PLAYER_MOVED);
        if (ls == null || ls.isEmpty()) {
            return;
        }
        try {
            moves.tick(serverTicks, GameAccess.players(gameServer),
                    m -> dispatch(HookPoint.PLAYER_MOVED, null, m), Facades::player);
        } catch (RuntimeException e) {
            if (!moveCheckFailed) {
                moveCheckFailed = true; // once: it would repeat every few ticks
                System.err.println("[arbor] player move check failed (not repeated): " + e);
            }
        }
    }

    private void hologramsJoined(Object serverPlayer) {
        try {
            holograms.refreshPlayer(serverPlayer);
        } catch (RuntimeException e) {
            System.err.println("[arbor] holograms on join failed: " + e);
        }
    }

    private void hologramsTick() {
        try {
            holograms.tick(serverTicks);
        } catch (RuntimeException e) {
            System.err.println("[arbor] hologram check failed: " + e);
        }
    }

    private void hologramsStopping() {
        try {
            holograms.removeAll();
        } catch (RuntimeException e) {
            System.err.println("[arbor] holograms on stop failed: " + e);
        }
    }

    private void modelsRun(Runnable action, String when) {
        try {
            action.run();
        } catch (RuntimeException e) {
            System.err.println("[arbor] models " + when + " failed: " + e);
        }
    }

    /** A mod failed to load: its models go too (called by the loader). */
    void removeModels(String modId) {
        models.removeMod(modId);
    }

    /** A mod failed to load: its holograms go (called by the loader). */
    void removeHolograms(String modId) {
        holograms.removeMod(modId);
    }

    /** A player is gone: boss bars let go of the object, the move tracker forgets them. */
    private void playerGone(Object serverPlayer) {
        try {
            bossBars.playerLeft(serverPlayer);
            holograms.playerLeft(serverPlayer);
            models.playerLeft(serverPlayer);
            moves.left(GameAccess.uuid(serverPlayer));
        } catch (RuntimeException e) {
            System.err.println("[arbor] player cleanup failed: " + e);
        }
    }

    /** Only the respawn after death (reason KILLED) makes a new player object that boss bars must be told about. */
    private void respawned(Object newPlayer, Object reason) {
        try {
            if (newPlayer != null && Facades.respawn(newPlayer, reason) != null && bossBars.size() > 0) {
                bossBars.playerRespawned(newPlayer);
            }
        } catch (RuntimeException e) {
            System.err.println("[arbor] boss bar respawn failed: " + e);
        }
    }

    private void network(String event, Object a, Object b) {
        try {
            switch (event) {
                case HookPoint.PAYLOAD_DECODED -> network.decoded(a, b);
                case HookPoint.PAYLOAD_ENCODE -> network.encode(a, b);
                case HookPoint.PAYLOAD_TO_SERVER -> network.received(a, b, true);
                default -> network.received(a, b, false);
            }
        } catch (ReflectiveOperationException e) {
            System.err.println("[arbor] network " + event + " failed: " + e);
        }
    }

    /** The mod-facing network view for one mod. */
    dev.danielstephenson.arbor.api.Network network(String modId) {
        return network.forMod(modId);
    }

    /** Where the network handshake gets this side's mod list from. */
    Networking networking() {
        return network;
    }

    ModRegistry modRegistry() {
        return modRegistry;
    }

    void modList(java.util.function.Supplier<List<String>> mods) {
        modList = mods;
    }

    /** The live server view every mod shares (see {@link Server}). */
    Server server() {
        return server;
    }

    /** The same view for one mod: only {@code holograms()} differs (its own list and cap). */
    Server server(String modId) {
        return modServers.computeIfAbsent(modId, LiveServer::new);
    }

    GameModels models() {
        return models;
    }

    GameHolograms holograms() {
        return holograms;
    }

    TickScheduler scheduler() {
        return scheduler;
    }

    /** Reads the current game server on every call; empty answers before it has started. */
    private final class LiveServer implements Server {
        private final String modId;

        LiveServer(String modId) {
            this.modId = modId;
        }

        @Override public dev.danielstephenson.arbor.api.Effects effects() {
            return effects;
        }

        @Override public dev.danielstephenson.arbor.api.Models models() {
            return models.forMod(modId == null ? "arbor" : modId);
        }

        @Override public dev.danielstephenson.arbor.api.MapImages mapImages() {
            return mapImages.forMod(modId == null ? "arbor" : modId);
        }

        @Override public dev.danielstephenson.arbor.api.Holograms holograms() {
            return holograms.forMod(modId == null ? "arbor" : modId);
        }

        @Override public long tickCount() { return serverTicks; }
        @Override public Object handle() { return gameServer; }

        @Override public List<Player> players() {
            Object s = gameServer;
            return s == null ? List.of() : GameAccess.players(s).stream().map(Facades::player).toList();
        }

        @Override public java.util.Optional<Player> player(String name) {
            Object s = gameServer;
            return s == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(Facades.player(GameAccess.playerByName(s, name)));
        }

        @Override public java.util.Optional<Player> player(java.util.UUID uuid) {
            Object s = gameServer;
            return s == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(Facades.player(GameAccess.player(s, uuid)));
        }

        @Override public java.util.Optional<java.util.UUID> playerId(String name) {
            Object s = gameServer;
            return s == null ? java.util.Optional.empty() : GameAccess.knownPlayerId(s, name);
        }

        @Override public java.util.List<String> knownPlayerNames() {
            Object s = gameServer;
            return s == null ? java.util.List.of() : GameAccess.knownPlayerNames(s);
        }

        @Override public void broadcast(String message) {
            Object s = gameServer;
            if (s == null) {
                throw new IllegalStateException("the server has not started yet");
            }
            GameAccess.broadcast(s, message);
        }

        @Override public void broadcast(dev.danielstephenson.arbor.api.Text text) {
            Object s = gameServer;
            if (s == null) {
                throw new IllegalStateException("the server has not started yet");
            }
            GameAccess.broadcastComponent(s, GameText.component(s, text));
        }

        @Override public ServerStats stats() { return ServerReach.stats(gameServer, startedNanos); }
        @Override public BossBar bossBar(String id) { return bossBars.bar(id); }
        @Override public Sidebar sidebar() { return sidebar; }

        @Override public java.util.Optional<String> blockAt(dev.danielstephenson.arbor.api.Location at) {
            Object s = gameServer;
            return s == null || at == null ? java.util.Optional.empty() : GameAccess.blockAt(s, at);
        }

        @Override public java.util.Optional<dev.danielstephenson.arbor.api.EntityHandle> entity(java.util.UUID uuid) {
            Object s = gameServer;
            return s == null || uuid == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(GameAccess.entityByUuid(s, uuid)).map(Facades::entityHandle);
        }

        @Override public List<dev.danielstephenson.arbor.api.EntityHandle> entitiesNear(
                dev.danielstephenson.arbor.api.Location center, double radius) {
            Object s = gameServer;
            return s == null || center == null ? List.of()
                    : GameAccess.entitiesNear(s, center, radius).stream().map(Facades::entityHandle).toList();
        }

        @Override public java.util.Optional<dev.danielstephenson.arbor.api.EntityHandle> spawn(
                String entityTypeId, dev.danielstephenson.arbor.api.Location at) {
            Object s = gameServer;
            return s == null || entityTypeId == null || at == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(GameAccess.spawnEntity(s, entityTypeId, at)).map(Facades::entityHandle);
        }

        @Override public boolean isLoaded(dev.danielstephenson.arbor.api.Location at) {
            Object s = gameServer;
            return s != null && at != null && WorldAccess.isLoaded(s, at);
        }

        @Override public java.util.Optional<String> blockState(dev.danielstephenson.arbor.api.Location at) {
            Object s = gameServer;
            return s == null || at == null ? java.util.Optional.empty() : WorldAccess.blockState(s, at);
        }

        @Override public java.util.Optional<dev.danielstephenson.arbor.api.ChunkSurface> chunkSurface(String dimension, int chunkX,
                int chunkZ, dev.danielstephenson.arbor.api.ChunkSurface.Kind kind) {
            Object s = gameServer;
            return s == null || dimension == null || kind == null ? java.util.Optional.empty()
                    : WorldAccess.chunkSurface(s, dimension, chunkX, chunkZ, kind);
        }

        @Override public boolean setBlockState(dev.danielstephenson.arbor.api.Location at, String state, boolean onlyIfReplaceable) {
            Object s = gameServer;
            return s != null && at != null && WorldAccess.setBlockState(s, at, state, onlyIfReplaceable);
        }

        @Override public List<dev.danielstephenson.arbor.api.EntityHandle> entitiesInBox(String dimension, double minX, double minY,
                double minZ, double maxX, double maxY, double maxZ) {
            Object s = gameServer;
            return s == null || dimension == null ? List.of()
                    : WorldAccess.entitiesInBox(s, dimension, minX, minY, minZ, maxX, maxY, maxZ).stream().map(Facades::entityHandle).toList();
        }

        @Override public boolean isContainer(dev.danielstephenson.arbor.api.Location at) {
            Object s = gameServer;
            return s != null && at != null && WorldAccess.isContainer(s, at);
        }

        @Override public java.util.Optional<dev.danielstephenson.arbor.api.EntityHandle> takeItem(
                dev.danielstephenson.arbor.api.Location container, String face, int count, dev.danielstephenson.arbor.api.Location dropAt) {
            Object s = gameServer;
            return s == null || container == null || dropAt == null ? java.util.Optional.empty()
                    : java.util.Optional.ofNullable(WorldAccess.takeItem(s, container, face, count, dropAt)).map(Facades::entityHandle);
        }

        @Override public int insertItem(dev.danielstephenson.arbor.api.EntityHandle itemEntity,
                dev.danielstephenson.arbor.api.Location container, String face, int max) {
            Object s = gameServer;
            return s == null || itemEntity == null || container == null ? 0
                    : WorldAccess.insertItem(s, itemEntity.handle(), container, face, max);
        }

        @Override public String toString() { return "Server(tick " + serverTicks + ")"; }
    }
}
