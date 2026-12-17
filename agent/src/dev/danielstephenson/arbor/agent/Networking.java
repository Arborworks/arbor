package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Message;
import dev.danielstephenson.arbor.api.Network;
import dev.danielstephenson.arbor.api.Player;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Arbor's channels over the game's custom payload packets. 26.3 decodes a payload id it does not know
 * as {@code DiscardedPayload} (only the id; its decoder skips the bytes, its encoder writes none) and
 * both sides ignore such payloads. Arbor's hooks (docs/hooks.md, "Network") keep the bytes for ids in
 * the {@code arbor} namespace when they are decoded, write them when Arbor sends one, and hand
 * received ones to mods on the game thread. Ids look like {@code arbor:<channel>/<session>-<n>}: a random
 * per-process session tag and a counter make every payload distinct (the tables are keyed by id; the
 * game may decode on a network thread and handle on the game thread).
 *
 * <p>Game names (javap, 26.3, both jars): {@code DiscardedPayload(Identifier)}, {@code .id()},
 * {@code Identifier.parse}, {@code ServerboundCustomPayloadPacket(CustomPacketPayload)},
 * {@code ClientboundCustomPayloadPacket(CustomPacketPayload)}, {@code .payload()},
 * {@code ServerGamePacketListenerImpl.player}, {@code ServerPlayer.connection},
 * {@code ServerCommonPacketListenerImpl.send(Packet)}, {@code Minecraft.getConnection()},
 * {@code ClientPacketListener.send(Packet)}, {@code BlockableEventLoop.execute(Runnable)}, and netty's
 * {@code ByteBuf.readableBytes/readerIndex/getBytes(int, byte[])/writeBytes(byte[])}.
 */
final class Networking {
    static final String NAMESPACE = "arbor";
    static final String HELLO = "arbor/hello";
    /**
     * Capabilities, after the hello (kept apart so an old peer, which reads the hello as a mod id list, is not
     * confused): the client sends {@code ui=<highest version>} once the server's hello arrived, the server answers
     * with the version both speak ({@code ui=0}: none) and the server's feature policies ({@code p.minimap=off}, see
     * {@link FeaturePolicies}); the server sends the full set again whenever a policy changes. An old peer ignores
     * the channel or the entries it does not know.
     */
    static final String CAPS = "arbor/caps";
    /** Server to client: the feature policies ({@code p.minimap=off,...}), sent after every caps answer and on change. */
    static final String POLICY = "arbor/policy";
    /** Server to client: the values of config keys the server's mods declared shared ({@link SharedSettings}). */
    static final String SETTINGS = "arbor/settings";
    /** Server-driven screens (U3b): screen messages to the client, and the client's events back. */
    static final String UI = "arbor/ui";
    static final String UI_EVENT = "arbor/uievent";
    /** The client mod set (fingerprint, hashes, policy): docs/mod-set-sync.md. Sent after the hello, answered by the client. */
    static final String MODSET = "arbor/modset";
    /** The registered item ids (sorted, comma separated), sent by the server on join and answered by the client. */
    static final String REGISTRY = "arbor/registry";
    /** Ticks a joining player gets to prove it has the server's registered items before it is removed. */
    static final long REGISTRY_GRACE_TICKS = Long.getLong("arbor.registry.grace-ticks", 100); // <= 0: no gate (tests)
    static final int MAX_TO_SERVER = 32767;
    static final int MAX_TO_CLIENT = 1048576;
    private static final Pattern CHANNEL = Pattern.compile("[a-z0-9_.-]+(/[a-z0-9_.-]+)?");
    private static final String PAYLOAD = "net.minecraft.network.protocol.common.custom.DiscardedPayload";
    private static final int MAX_PENDING = 256;

    private final Supplier<Object> gameServer;
    private final Supplier<Object> gameClient;
    private final Supplier<List<String>> mods;
    private final AtomicLong sequence = new AtomicLong();
    /** Bytes of payloads Arbor sent, until the game encodes them (weak: dropped with the payload). */
    private final Map<Object, byte[]> outgoing = Collections.synchronizedMap(new WeakHashMap<>());
    /** Decoded, not yet handled, by payload id (unique per sender: session tag + counter), oldest first. */
    private final Map<String, byte[]> decoded = Collections.synchronizedMap(new java.util.LinkedHashMap<>());
    /** Makes this side's payload ids distinct from every other sender's. */
    private final String session = Long.toHexString(new java.security.SecureRandom().nextLong() & Long.MAX_VALUE);
    private final Map<String, List<BiConsumer<Player, Message>>> fromPlayers = new ConcurrentHashMap<>();
    private final Map<String, List<Consumer<Message>>> fromServer = new ConcurrentHashMap<>();
    private final List<Consumer<Player>> playerReady = new CopyOnWriteArrayList<>();
    private final List<Consumer<List<String>>> serverReady = new CopyOnWriteArrayList<>();
    private final Set<UUID> arborPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> registryOk = ConcurrentHashMap.newKeySet();
    /** Login phase: the registry list each connecting client answered (by configuration listener), weakly held. */
    private final Map<Object, String> configReplies = Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<Object> configRefused = Collections.synchronizedSet(
            java.util.Collections.newSetFromMap(new WeakHashMap<>()));
    private volatile Supplier<List<String>> registered = List::of;
    private volatile dev.danielstephenson.arbor.api.Scheduler gateScheduler;
    private volatile boolean serverHasArbor;
    /** Server side: the server screen wire version agreed with each Arbor player (absent: none). */
    private final Map<UUID, Integer> uiVersions = new ConcurrentHashMap<>();
    /** Client side: the server screen wire version agreed with the server (0: none). */
    private volatile int serverUiVersion;
    private volatile List<String> serverMods = List.of();
    /** Server side: the feature policies sent to Arbor clients; the game handle of each Arbor player to resend to. */
    private final FeaturePolicies policies = new FeaturePolicies();
    private final Map<UUID, Object> arborHandles = new ConcurrentHashMap<>();
    private volatile boolean policyFileRead;
    private volatile ModSync modSync;
    /** Server side: players who sent a readable mod set answer (whatever it said). */
    private final Set<UUID> modsetAnswered = ConcurrentHashMap.newKeySet();
    /** Client side: tells the listeners about the server's mod set and the diff against this client's. */
    private final List<BiConsumer<ModSet.Message, ModSet.Diff>> modsetListeners = new CopyOnWriteArrayList<>();
    private volatile boolean serverModSetCurrent;
    /** Client side: the policies of the server we are connected to. */
    private volatile Map<String, String> serverPolicies = Map.of();

    Networking(Supplier<Object> gameServer, Supplier<Object> gameClient, Supplier<List<String>> mods) {
        this.gameServer = gameServer;
        this.gameClient = gameClient;
        this.mods = mods;
        ServerScreens.install(new ServerScreens(new ServerScreens.Transport() {
            @Override public boolean hasArbor(Player player) { return arborPlayers.contains(player.uuid()); }
            @Override public int uiVersion(Player player) { return Networking.this.uiVersion(player); }
            @Override public boolean send(Player player, byte[] data) { return sendToPlayer(player, UI, data); }
        }, System::nanoTime, ServerScreens.DEFAULT_MAX_OPEN));
    }

    /** The client side of server screens (set once by the event bus); it gets every {@code arbor/ui} message. */
    private volatile java.util.function.Consumer<byte[]> uiMessages = d -> {};

    void onUiMessage(java.util.function.Consumer<byte[]> receiver) {
        this.uiMessages = receiver;
    }

    // ---- hooks ----

    /** {@code DiscardedPayload} decoder, before it skips the bytes: keep them for Arbor ids. */
    void decoded(Object id, Object buf) throws ReflectiveOperationException {
        String key = String.valueOf(id);
        if (!key.startsWith(NAMESPACE + ":")) {
            return;
        }
        int length = (Integer) Reflect.call(buf, "readableBytes");
        int at = (Integer) Reflect.call(buf, "readerIndex");
        byte[] data = new byte[length];
        Reflect.call(buf, "getBytes", at, data);
        synchronized (decoded) {
            if (decoded.size() >= MAX_PENDING) {
                Iterator<String> oldest = decoded.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
            decoded.put(key, data);
        }
    }

    /** {@code DiscardedPayload} encoder: write the bytes of a payload Arbor sent. */
    void encode(Object payload, Object buf) throws ReflectiveOperationException {
        byte[] data = outgoing.get(payload);
        if (data != null) {
            Reflect.call(buf, "writeBytes", (Object) data);
        }
    }

    /** {@code handleCustomPayload} of either side (network thread). */
    void received(Object listener, Object packet, boolean serverSide) throws ReflectiveOperationException {
        Object payload = Reflect.call(packet, "payload");
        if (!payload.getClass().getName().equals(PAYLOAD)) {
            return;
        }
        String id = String.valueOf(Reflect.call(payload, "id"));
        if (!id.startsWith(NAMESPACE + ":")) {
            return;
        }
        byte[] data = take(id);
        if (data == null) {
            ModLoader.log("network: no data kept for " + id + "; dropped");
            return;
        }
        String channel = channelOf(id);
        if (serverSide) {
            Object player;
            try {
                player = listener.getClass().getField("player").get(listener);
            } catch (NoSuchFieldException e) {
                // configuration phase: no player yet; the registry answer is kept for the gate at the end of it
                if (channel.equals(REGISTRY)) {
                    configReplies.put(listener, new String(data, StandardCharsets.UTF_8));
                }
                return;
            }
            Object p = player;
            onGameThread(gameServer.get(), () -> fromPlayer(p, channel, data));
        } else if (channel.equals(REGISTRY) && listener.getClass().getName().endsWith("ClientConfigurationPacketListenerImpl")) {
            answerRegistryInConfiguration(listener); // login phase: answer at once, on this thread
        } else {
            onGameThread(gameClient.get(), () -> fromServer(channel, data));
        }
    }

    /** Client, configuration phase: the server asked which registered items we have; answer on the listener. */
    private void answerRegistryInConfiguration(Object listener) throws ReflectiveOperationException {
        String mine = String.join(",", registered.get());
        Object packet = Reflect.create(Reflect.gameClass(listener,
                "net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket"),
                payload(listener, REGISTRY, mine.getBytes(StandardCharsets.UTF_8)));
        Reflect.call(listener, "send", packet);
        ModLoader.log("network: answered the server's registry query during login with (" + mine + ")");
    }

    /** Server, entry of {@code startConfiguration}: ask the connecting client for its registered items. */
    void configStarted(Object listener) {
        List<String> ids = registered.get();
        if (ids.isEmpty() || REGISTRY_GRACE_TICKS <= 0) {
            return;
        }
        try {
            Object packet = Reflect.create(Reflect.gameClass(listener,
                    "net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket"),
                    payload(listener, REGISTRY, String.join(",", ids).getBytes(StandardCharsets.UTF_8)));
            Reflect.call(listener, "send", packet);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("network: could not send the registry query during login: " + e);
        }
    }

    /**
     * Server, {@code handleConfigurationFinished} (cancellable): the client leaves the configuration phase. A
     * client that did not answer the registry query with the same list is disconnected here, before the player
     * is placed in the world and before any inventory or item is sent to it. True = refused (the game's
     * method is skipped). Off when no item is registered or the grace is {@code <= 0} (like the in-game gate).
     */
    boolean refuseAtLogin(Object listener) {
        List<String> ids = registered.get();
        if (ids.isEmpty() || REGISTRY_GRACE_TICKS <= 0) {
            return false;
        }
        String mine = String.join(",", ids);
        String theirs = configReplies.get(listener);
        if (mine.equals(theirs)) {
            return false;
        }
        String message = theirs == null
                ? "This server needs the Arbor client with its registered items (" + mine + "); your game does not have them."
                : "Registered items differ. Server: [" + mine + "], yours: [" + theirs + "]";
        if (configRefused.add(listener)) {
            ModLoader.log("network: refusing " + profileName(listener) + " at login, before any item is sent: " + message);
            try {
                Reflect.call(listener, "disconnect", GameAccess.text(listener, message));
            } catch (ReflectiveOperationException | RuntimeException e) {
                ModLoader.log("network: could not disconnect at login: " + e);
                configRefused.remove(listener);
                return false; // fail open to the in-game gate
            }
        }
        return true;
    }

    private static String profileName(Object listener) {
        try {
            java.lang.reflect.Field f = listener.getClass().getDeclaredField("gameProfile");
            f.setAccessible(true);
            return String.valueOf(Reflect.call(f.get(listener), "name"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "a connecting player";
        }
    }

    void playerJoined(Object player) {
        send(player, HELLO, String.join(",", mods.get()).getBytes(StandardCharsets.UTF_8), false);
        modsetJoined(player);
        registryJoined(player);
    }

    /** The mod set sync of this side (set once by the mod loader); null: no mod set messages (tests). */
    void modSync(ModSync sync) {
        this.modSync = sync;
    }

    ModSync modSync() {
        return modSync;
    }

    /** Client side: {@code listener} gets each server mod set message with the diff against this client's set. */
    void onServerModSet(BiConsumer<ModSet.Message, ModSet.Diff> listener) {
        modsetListeners.add(listener);
    }

    /** Whether {@link ModSync#lastServer()} belongs to the server we are connected to now. */
    boolean serverModSetCurrent() {
        return serverModSetCurrent;
    }

    private void modsetJoined(Object player) {
        ModSync sync = modSync;
        if (sync == null || sync.side() != dev.danielstephenson.arbor.api.Side.SERVER) {
            return;
        }
        try {
            send(player, MODSET, sync.serverMessage().getBytes(StandardCharsets.UTF_8), false);
        } catch (RuntimeException e) {
            ModLoader.log("modsync: could not send the mod set: " + e);
            return;
        }
        if (sync.policy() != ModSync.Policy.REQUIRE) {
            return;
        }
        UUID id = GameAccess.uuid(player);
        dev.danielstephenson.arbor.api.Scheduler scheduler = gateScheduler;
        if (scheduler != null && sync.graceTicks() > 0) {
            scheduler.runLater(sync.graceTicks(), () -> {
                if (arborPlayers.contains(id) && !modsetAnswered.contains(id) && online(player)) {
                    kick(player, "This server needs Arbor 0.8.0 or later to check your mods (it requires the server's mod set).");
                }
            });
        }
    }

    /** Server: the client's answer to the mod set message. */
    private void judgeModSet(Object player, Player p, byte[] data) {
        ModSync sync = modSync;
        if (sync == null || sync.side() != dev.danielstephenson.arbor.api.Side.SERVER || !arborPlayers.contains(p.uuid())) {
            return;
        }
        ModSet.Message reply;
        try {
            if (data.length > MAX_TO_SERVER) {
                throw new IllegalArgumentException("too long");
            }
            reply = ModSet.parse(new String(data, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            ModLoader.log("modsync: " + p.name() + " sent an unreadable mod set (" + e.getMessage() + ")");
            return;
        }
        modsetAnswered.add(p.uuid());
        ModSync.Verdict v = sync.judge(reply);
        ModLoader.log("modsync: " + p.name() + ": " + v.text() + "; policy " + sync.policy().wire());
        if (!v.blocks() || sync.policy() != ModSync.Policy.REQUIRE) {
            return;
        }
        long grace = sync.graceTicks();
        String message = "This server requires its mod set: " + v.summary() + ". Open Mods, use the match button, then rejoin.";
        dev.danielstephenson.arbor.api.Scheduler scheduler = gateScheduler;
        if (scheduler != null && grace > 0) {
            scheduler.runLater(grace, () -> {
                if (online(player)) {
                    kick(player, message);
                }
            });
        } else {
            kick(player, message);
        }
    }

    /** Where the registered item ids and a scheduler for the join gate come from (set once by the event bus). */
    void registry(Supplier<List<String>> ids, dev.danielstephenson.arbor.api.Scheduler scheduler) {
        this.registered = ids;
        this.gateScheduler = scheduler;
    }

    /**
     * A server that registered items for real cannot serve a client that lacks them: that client would
     * be sent item ids its own registry does not have and its decoder drops the connection (verified,
     * docs/registries-phase0.md). So the server sends its list, expects the same list back, and removes
     * a player who has not answered correctly within {@link #REGISTRY_GRACE_TICKS} with a readable message.
     */
    private void registryJoined(Object player) {
        List<String> ids = registered.get();
        if (ids.isEmpty()) {
            return;
        }
        String mine = String.join(",", ids);
        send(player, REGISTRY, mine.getBytes(StandardCharsets.UTF_8), false);
        UUID id = GameAccess.uuid(player);
        dev.danielstephenson.arbor.api.Scheduler scheduler = gateScheduler;
        if (scheduler != null && REGISTRY_GRACE_TICKS > 0) {
            scheduler.runLater(REGISTRY_GRACE_TICKS, () -> {
                if (!registryOk.contains(id) && online(player)) {
                    kick(player, "This server needs the Arbor client with its registered items (" + mine
                            + "); your game does not have them.");
                }
            });
        }
    }

    private static boolean online(Object player) {
        try {
            return !Boolean.TRUE.equals(Reflect.call(player, "hasDisconnected"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private void kick(Object player, String message) {
        ModLoader.log("network: removing " + Facades.player(player).name() + ": " + message);
        GameAccess.unchecked("ServerGamePacketListenerImpl.disconnect", () -> Reflect.call(
                player.getClass().getField("connection").get(player), "disconnect", GameAccess.text(player, message)));
    }

    void playerLeft(Object player) {
        try {
            registryOk.remove(GameAccess.uuid(player));
            modsetAnswered.remove(GameAccess.uuid(player));
            arborPlayers.remove(GameAccess.uuid(player));
            uiVersions.remove(GameAccess.uuid(player));
            arborHandles.remove(GameAccess.uuid(player));
            ServerScreens.active().playerLeft(GameAccess.uuid(player));
        } catch (RuntimeException e) {
            // not a real player (tests); nothing to forget
        }
    }

    /** Back on the title screen: no server any more. */
    private volatile Supplier<byte[]> settingsSource = () -> new byte[0];
    private volatile Consumer<byte[]> settingsSink = d -> {};

    /** Where the server's shared settings come from, and who gets the server's (null: left the server). */
    void sharedSettings(Supplier<byte[]> source, Consumer<byte[]> sink) {
        this.settingsSource = source;
        this.settingsSink = sink;
    }

    /** Server side: the shared settings changed; every Arbor player gets the set again. */
    void sharedSettingsChanged() {
        policiesChanged();
    }

    void clientDisconnected() {
        settingsSink.accept(null);
        serverHasArbor = false;
        serverUiVersion = 0;
        serverPolicies = Map.of();
        serverMods = List.of();
        serverModSetCurrent = false;
    }

    /** Arbor's own listener for the server's hello (client side): {@code listener} gets the server's mod ids. */
    void onServerHello(Consumer<List<String>> listener) {
        serverReady.add(listener);
    }

    /** Whether the server we are connected to answered with its hello (client side). */
    boolean serverHasArbor() {
        return serverHasArbor;
    }

    /** Server side: the server-screen wire version agreed with this player (0: none, e.g. vanilla or old Arbor client). */
    int uiVersion(Player player) {
        return uiVersions.getOrDefault(player.uuid(), 0);
    }

    /** Client side: the server's policy for {@code key}, empty when it said nothing. */
    java.util.Optional<String> serverPolicy(String key) {
        return java.util.Optional.ofNullable(serverPolicies.get(key));
    }

    /** Server side: sets a feature policy and sends the new set to every Arbor player. */
    void setPolicy(String key, String value) {
        readPolicyFile();
        policies.set(key, value);
        ModLoader.log("network: feature policy " + key + "=" + value);
        policiesChanged();
    }

    void clearPolicy(String key) {
        readPolicyFile();
        policies.clear(key);
        ModLoader.log("network: feature policy " + key + " cleared");
        policiesChanged();
    }

    /**
     * Resends the policy set to every Arbor player, on the server thread, looking each player up again by uuid
     * (the game replaces the player object on respawn).
     */
    private void policiesChanged() {
        Object any = arborHandles.values().stream().findFirst().orElse(null);
        if (any == null) {
            return;
        }
        Runnable resend = () -> arborHandles.forEach((id, stale) -> {
            Integer ui = uiVersions.get(id);
            if (ui != null) { // answered the caps already; the others get the set with their answer
                sendCaps(currentHandle(id, stale), ui);
            }
        });
        Object server = serverOrNull(any);
        if (server == null) {
            resend.run();
            return;
        }
        try {
            onGameThread(server, resend);
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("network: could not queue the policy resend: " + e);
        }
    }

    /** The player's current game object (server thread), the stored one when the lookup is not possible. */
    private Object currentHandle(UUID id, Object stale) {
        try {
            Object server = serverOrNull(stale);
            Object fresh = server == null ? null : GameAccess.player(server, id);
            return fresh == null ? stale : fresh;
        } catch (RuntimeException e) {
            return stale;
        }
    }

    private static Object serverOrNull(Object player) {
        try {
            return GameAccess.serverOf(player);
        } catch (RuntimeException e) {
            return null; // not a real player (tests)
        }
    }

    /**
     * Old peers read {@code arbor/caps} only up to 256 characters, so the caps answer is just {@code ui=N}; the
     * policies follow on their own channel, which an old peer does not listen on.
     */
    private void sendCaps(Object player, int ui) {
        send(player, CAPS, FeaturePolicies.encodeCaps(ui).getBytes(StandardCharsets.UTF_8), false);
        send(player, POLICY, FeaturePolicies.encodePolicies(policies.snapshot()).getBytes(StandardCharsets.UTF_8), false);
        byte[] settings = settingsSource.get();
        if (settings.length > 0) {
            send(player, SETTINGS, settings, false);
        }
    }

    /** {@code config/arbor-policies.properties} in the server folder, read once, before the first policy is used. */
    private synchronized void readPolicyFile() {
        if (!policyFileRead) {
            policyFileRead = true;
            policies.load(java.nio.file.Path.of("config", "arbor-policies.properties"),
                    msg -> ModLoader.log("network: policy file: " + msg));
        }
    }

    /** Client side: the server-screen wire version agreed with the server (0: none). */
    int serverUiVersion() {
        return serverUiVersion;
    }

    /** The mod ids the server's hello listed (empty when not connected to an Arbor server). */
    List<String> serverMods() {
        return serverMods;
    }

    // ---- dispatch (game thread) ----

    private void fromPlayer(Object player, String channel, byte[] data) {
        Player p = Facades.player(player);
        if (channel.equals(REGISTRY)) {
            String theirs = new String(data, StandardCharsets.UTF_8);
            String mine = String.join(",", registered.get());
            if (theirs.equals(mine)) {
                registryOk.add(p.uuid());
                ModLoader.log("network: " + p.name() + " has the same registered items (" + mine + ")");
            } else {
                kick(player, "Registered items differ. Server: [" + mine + "], yours: [" + theirs + "]");
            }
            return;
        }
        if (channel.equals(HELLO)) {
            if (arborPlayers.add(p.uuid())) {
                arborHandles.put(p.uuid(), player);
                ModLoader.log("network: " + p.name() + " runs Arbor (client mods: " + new String(data, StandardCharsets.UTF_8) + ")");
                playerReady.forEach(l -> safely("player ready", () -> l.accept(p)));
            }
            return;
        }
        if (channel.equals(MODSET)) {
            judgeModSet(player, p, data);
            return;
        }
        if (channel.equals(CAPS)) {
            if (arborPlayers.contains(p.uuid())) { // only after the hello
                int agreed = UiWire.negotiate(UiWireLimits.VERSION, UiWire.parseUiVersion(
                        data.length > FeaturePolicies.MAX_CAPS_BYTES ? "" : new String(data, StandardCharsets.UTF_8)));
                readPolicyFile();
                uiVersions.put(p.uuid(), agreed);
                sendCaps(player, agreed);
                ModLoader.log("network: " + p.name() + " server screens: " + (agreed == 0 ? "not supported" : "wire version " + agreed));
            }
            return;
        }
        if (channel.equals(UI_EVENT)) {
            ServerScreens.active().fromClient(p, data);
            return;
        }
        List<BiConsumer<Player, Message>> handlers = fromPlayers.get(channel);
        if (handlers == null) {
            ModLoader.log("network: nobody listens on " + channel + " (from " + p.name() + ")");
            return;
        }
        for (BiConsumer<Player, Message> h : handlers) {
            safely(channel, () -> h.accept(p, new Message(channel, data.clone())));
        }
    }

    /** Client: the server's mod set arrived: keep it, log the comparison, answer with this client's set. */
    private void clientModSet(byte[] data) {
        ModSync sync = modSync;
        if (sync == null || sync.side() != dev.danielstephenson.arbor.api.Side.CLIENT) {
            return;
        }
        ModSet.Message m;
        try {
            m = ModSet.parse(new String(data, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            ModLoader.log("modsync: the server's mod set is unreadable (" + e.getMessage() + ")");
            return;
        }
        sync.serverHost(joinedHost());
        ModSet.Diff diff = sync.serverMessage(m);
        serverModSetCurrent = true;
        String mine = sync.fingerprint();
        ModLoader.log("modsync: server mod set fp " + m.fingerprint() + ", this client fp " + mine + ", policy " + m.policy()
                + ": " + diff.summary());
        sendToServer(MODSET, sync.clientReply().getBytes(StandardCharsets.UTF_8));
        modsetListeners.forEach(l -> safely("mod set", () -> l.accept(m, diff)));
    }

    /** The host of the server this client joined ({@code ServerData.ip} without its port), or empty when unknown. */
    private String joinedHost() {
        try {
            Object server = Reflect.call(gameClient.get(), "getCurrentServer");
            if (server == null) {
                return "";
            }
            return hostOf(String.valueOf(server.getClass().getField("ip").get(server)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    /** {@code host}, {@code host:port}, {@code [v6]:port} or a bare IPv6 address, to the host alone. */
    static String hostOf(String address) {
        String a = address.strip();
        if (a.startsWith("[")) {
            int end = a.indexOf(']');
            return end > 0 ? a.substring(1, end) : "";
        }
        int colon = a.indexOf(':');
        return colon < 0 || colon != a.lastIndexOf(':') ? a : a.substring(0, colon);
    }

    private void fromServer(String channel, byte[] data) {
        if (channel.equals(REGISTRY)) {
            String mine = String.join(",", registered.get());
            String theirs = new String(data, StandardCharsets.UTF_8);
            ModLoader.log("network: registered items " + (mine.equals(theirs) ? "match the server's (" + mine + ")"
                    : "DIFFER, server [" + theirs + "], this client [" + mine + "]"));
            sendToServer(REGISTRY, mine.getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (channel.equals(HELLO)) {
            List<String> serverMods = data.length == 0 ? List.of()
                    : List.of(new String(data, StandardCharsets.UTF_8).split(","));
            this.serverMods = serverMods;
            serverHasArbor = true;
            ModLoader.log("network: the server runs Arbor (server mods: " + String.join(", ", serverMods) + ")");
            sendToServer(HELLO, String.join(",", mods.get()).getBytes(StandardCharsets.UTF_8));
            sendToServer(CAPS, UiWire.capability().getBytes(StandardCharsets.UTF_8));
            serverReady.forEach(l -> safely("server ready", () -> l.accept(serverMods)));
            return;
        }
        if (channel.equals(MODSET)) {
            if (serverHasArbor) {
                clientModSet(data);
            }
            return;
        }
        if (channel.equals(CAPS)) {
            if (serverHasArbor) { // only after the server's hello
                String caps = data.length > FeaturePolicies.MAX_CAPS_BYTES ? "" : new String(data, StandardCharsets.UTF_8);
                serverUiVersion = UiWire.negotiate(UiWireLimits.VERSION, UiWire.parseUiVersion(caps));
                ModLoader.log("network: server screens with this server: " + (serverUiVersion == 0 ? "not supported" : "wire version " + serverUiVersion));
            }
            return;
        }
        if (channel.equals(POLICY)) {
            if (serverHasArbor) {
                Map<String, String> told = FeaturePolicies.parse(
                        data.length > FeaturePolicies.MAX_CAPS_BYTES ? "" : new String(data, StandardCharsets.UTF_8));
                if (!told.equals(serverPolicies)) {
                    ModLoader.log("network: server feature policies: " + (told.isEmpty() ? "none" : told));
                }
                serverPolicies = Map.copyOf(told);
            }
            return;
        }
        if (channel.equals(SETTINGS)) {
            if (serverHasArbor && data.length <= SharedSettings.MAX_BYTES) {
                safely(channel, () -> settingsSink.accept(data.clone()));
            }
            return;
        }
        if (channel.equals(UI)) {
            if (serverHasArbor && serverUiVersion >= 1) {
                uiMessages.accept(data);
            }
            return;
        }
        List<Consumer<Message>> handlers = fromServer.get(channel);
        if (handlers == null) {
            ModLoader.log("network: nobody listens on " + channel + " (from the server)");
            return;
        }
        for (Consumer<Message> h : handlers) {
            safely(channel, () -> h.accept(new Message(channel, data.clone())));
        }
    }

    // ---- sending ----

    boolean sendToPlayer(Player player, String channel, byte[] data) {
        if (!arborPlayers.contains(player.uuid())) {
            return false;
        }
        return send(player.handle(), channel, data, true);
    }

    boolean sendToServer(String channel, byte[] data) {
        Object client = gameClient.get();
        if (client == null || (!serverHasArbor && !channel.equals(HELLO))) {
            return false;
        }
        if (data.length > MAX_TO_SERVER) {
            ModLoader.log("network: " + data.length + " bytes on " + channel + " is over the game's limit of " + MAX_TO_SERVER + " to the server; not sent");
            return false;
        }
        try {
            Object connection = Reflect.call(client, "getConnection");
            if (connection == null) {
                return false;
            }
            Object packet = Reflect.create(Reflect.gameClass(client,
                    "net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket"), payload(client, channel, data));
            Reflect.call(connection, "send", packet);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("network: could not send on " + channel + ": " + e);
            return false;
        }
    }

    private boolean send(Object gamePlayer, String channel, byte[] data, boolean fromMod) {
        if (data.length > MAX_TO_CLIENT) {
            ModLoader.log("network: " + data.length + " bytes on " + channel + " is over the game's limit of " + MAX_TO_CLIENT + " to a client; not sent");
            return false;
        }
        try {
            Object packet = Reflect.create(Reflect.gameClass(gamePlayer,
                    "net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket"), payload(gamePlayer, channel, data));
            Object connection = gamePlayer.getClass().getField("connection").get(gamePlayer);
            Reflect.call(connection, "send", packet);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (fromMod) {
                ModLoader.log("network: could not send on " + channel + ": " + e);
            }
            return false;
        }
    }

    private Object payload(Object anchor, String channel, byte[] data) throws ReflectiveOperationException {
        Class<?> identifier = Reflect.gameClass(anchor, "net.minecraft.resources.Identifier");
        Object id = Reflect.call(identifier, "parse", NAMESPACE + ":" + channel + "/" + session + "-" + sequence.incrementAndGet());
        Object payload = Reflect.create(Reflect.gameClass(anchor, PAYLOAD), id);
        outgoing.put(payload, data.clone());
        return payload;
    }

    // ---- helpers ----

    private byte[] take(String id) {
        return decoded.remove(id);
    }

    /** {@code arbor:hello/ping/3f2a-17} -> {@code hello/ping}. */
    static String channelOf(String id) {
        String path = id.substring(NAMESPACE.length() + 1);
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    static void checkChannel(String channel) {
        if (channel == null || !CHANNEL.matcher(channel).matches() || channel.startsWith("arbor/")) {
            throw new IllegalArgumentException("bad channel name " + channel
                    + ": one or two segments of [a-z0-9_.-] separated by '/', not starting with arbor/");
        }
    }

    private static void onGameThread(Object loop, Runnable task) throws ReflectiveOperationException {
        if (loop == null) {
            task.run();
            return;
        }
        Reflect.call(loop, "execute", task);
    }

    private static void safely(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            ModLoader.log("network: a handler failed in " + what + ": " + t);
        }
    }

    // ---- the per-mod view ----

    Network forMod(String modId) {
        Networking net = this;
        return new Network() {
            @Override public void onMessageFromPlayer(String channel, BiConsumer<Player, Message> handler) {
                checkChannel(channel);
                fromPlayers.computeIfAbsent(channel, k -> new CopyOnWriteArrayList<>()).add((p, m) -> {
                    try {
                        handler.accept(p, m);
                    } catch (Throwable t) {
                        ModFailures.report(modId, "network " + channel, t);
                    }
                });
            }
            @Override public void onPlayerReady(Consumer<Player> listener) {
                playerReady.add(p -> {
                    try {
                        listener.accept(p);
                    } catch (Throwable t) {
                        ModFailures.report(modId, "player ready", t);
                    }
                });
            }
            @Override public boolean hasArbor(Player player) { return arborPlayers.contains(player.uuid()); }
            @Override public boolean sendToPlayer(Player player, String channel, byte[] data) {
                checkChannel(channel);
                return net.sendToPlayer(player, channel, data);
            }
            @Override public void onMessageFromServer(String channel, Consumer<Message> handler) {
                checkChannel(channel);
                fromServer.computeIfAbsent(channel, k -> new CopyOnWriteArrayList<>()).add(m -> {
                    try {
                        handler.accept(m);
                    } catch (Throwable t) {
                        ModFailures.report(modId, "network " + channel, t);
                    }
                });
            }
            @Override public void onServerReady(Consumer<List<String>> listener) {
                serverReady.add(l -> {
                    try {
                        listener.accept(l);
                    } catch (Throwable t) {
                        ModFailures.report(modId, "server ready", t);
                    }
                });
            }
            @Override public boolean serverHasArbor() { return serverHasArbor; }
            @Override public void setFeaturePolicy(String key, String value) { net.setPolicy(key, value); }
            @Override public void clearFeaturePolicy(String key) { net.clearPolicy(key); }
            @Override public boolean sendToServer(String channel, byte[] data) {
                checkChannel(channel);
                return net.sendToServer(channel, data);
            }
            @Override public String toString() { return "network of " + modId; }
        };
    }
}
