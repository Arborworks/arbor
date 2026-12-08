package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.BlockEvent;
import dev.danielstephenson.mclathe.api.Cancellable;
import dev.danielstephenson.mclathe.api.CancellableBlockEvent;
import dev.danielstephenson.mclathe.api.CancellableChat;
import dev.danielstephenson.mclathe.api.ChatMessage;
import dev.danielstephenson.mclathe.api.Client;
import dev.danielstephenson.mclathe.api.ClientEvents;
import dev.danielstephenson.mclathe.api.Events;
import dev.danielstephenson.mclathe.api.HudCanvas;
import dev.danielstephenson.mclathe.api.Player;
import dev.danielstephenson.mclathe.api.Server;
import dev.danielstephenson.mclathe.bridge.LatheBridge;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Receives bridge events and fans them out to mod listeners. Each event has a converter from the
 * raw game subjects to an API facade; the facade is built once per event, only if someone listens.
 */
final class EventBus implements LatheBridge.Sink {

    private record Listener(String modId, Consumer<Object> callback) {}

    private final Map<String, List<Listener>> listeners = new ConcurrentHashMap<>();
    private final Map<String, BiFunction<Object, Object, Object>> converters = new ConcurrentHashMap<>();
    private final CommandRegistry commands;
    private final TickScheduler scheduler = new TickScheduler();
    /** The running MinecraftServer, captured from the first server event. */
    private volatile Object gameServer;
    private final Server server = new LiveServer();
    private volatile long serverTicks;
    private volatile long clientTicks;

    EventBus(CommandRegistry commands) {
        this.commands = commands;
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
        converters.put(HookPoint.HUD_TEXT, Facades::hud);
        converters.put(HookPoint.CLIENT_STARTED, (a, b) -> client(a));
        converters.put(HookPoint.TITLE_SCREEN, (a, b) -> client(a));
        converters.put(HookPoint.CLIENT_TICK, (a, b) -> client(a));
        converters.put(HookPoint.CLIENT_STOPPING, (a, b) -> client(a));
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

    /** Cancellable events: every listener runs; true if any of them cancelled (even one that then threw). */
    @Override
    public boolean cancelled(String event, Object a, Object b) {
        return dispatch(event, a, b) instanceof Cancellable c && c.isCancelled();
    }

    /** Runs the listeners; returns the facade they saw, or null if nobody listened. */
    private Object dispatch(String event, Object a, Object b) {
        switch (event) {
            case HookPoint.SERVER_STARTED, HookPoint.SERVER_STOPPING -> gameServer = a;
            case HookPoint.SERVER_TICK -> {
                gameServer = a;
                serverTicks++;
                scheduler.tick();
            }
            case HookPoint.CLIENT_TICK -> clientTicks++;
            case HookPoint.COMMANDS_CREATED -> {
                commands.install(a);
                return null;
            }
            default -> { }
        }
        BiFunction<Object, Object, Object> convert = converters.get(event);
        if (convert == null) {
            System.err.println("[mc-lathe] unknown event " + event);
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
        for (Listener l : ls) {
            try {
                l.callback().accept(value);
            } catch (Throwable t) {
                System.err.println("[mc-lathe] mod " + l.modId() + " failed in " + event + ": " + t);
            }
        }
        return value;
    }

    /** The live server view every mod shares (see {@link Server}). */
    Server server() {
        return server;
    }

    TickScheduler scheduler() {
        return scheduler;
    }

    /** Reads the current game server on every call; empty answers before it has started. */
    private final class LiveServer implements Server {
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

        @Override public void broadcast(String message) {
            Object s = gameServer;
            if (s == null) {
                throw new IllegalStateException("the server has not started yet");
            }
            GameAccess.broadcast(s, message);
        }

        @Override public java.util.Optional<String> blockAt(dev.danielstephenson.mclathe.api.Location at) {
            Object s = gameServer;
            return s == null || at == null ? java.util.Optional.empty() : GameAccess.blockAt(s, at);
        }

        @Override public String toString() { return "Server(tick " + serverTicks + ")"; }
    }

    private Client client(Object handle) {
        long count = clientTicks;
        return new Client() {
            @Override public long tickCount() { return count; }
            @Override public Object handle() { return handle; }
        };
    }
}
