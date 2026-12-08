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
    private volatile long serverTicks;
    private volatile long clientTicks;

    EventBus(CommandRegistry commands) {
        this.commands = commands;
        converters.put(HookPoint.SERVER_STARTED, (a, b) -> server(a));
        converters.put(HookPoint.SERVER_TICK, (a, b) -> server(a));
        converters.put(HookPoint.SERVER_STOPPING, (a, b) -> server(a));
        converters.put(HookPoint.PLAYER_JOINED, (a, b) -> Facades.player(a));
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
            case HookPoint.SERVER_TICK -> serverTicks++;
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
        for (Listener l : ls) {
            try {
                l.callback().accept(value);
            } catch (Throwable t) {
                System.err.println("[mc-lathe] mod " + l.modId() + " failed in " + event + ": " + t);
            }
        }
        return value;
    }

    private Server server(Object handle) {
        long count = serverTicks;
        return new Server() {
            @Override public long tickCount() { return count; }
            @Override public Object handle() { return handle; }
        };
    }

    private Client client(Object handle) {
        long count = clientTicks;
        return new Client() {
            @Override public long tickCount() { return count; }
            @Override public Object handle() { return handle; }
        };
    }
}
