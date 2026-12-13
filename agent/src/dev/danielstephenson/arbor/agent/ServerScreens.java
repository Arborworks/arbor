package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.ScreenEvents;
import dev.danielstephenson.arbor.api.ScreenSession;
import dev.danielstephenson.arbor.api.UiLimits;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Server-driven screens (milestone U3b), server side: the sessions of every player, and the checks on what a
 * client sends back. A client is not trusted: an event for an unknown or closed session, out of order, naming a
 * widget that is not in the tree (or not of the right kind), too fast, too big or malformed is logged (rarely) and
 * dropped. Nothing here throws into the game; a mod's handler that throws is logged and the screen stays.
 * Calls may come from the server thread, the network thread and a mod's own threads, so every entry point takes one lock.
 */
final class ServerScreens {
    /** What the screens need from the network layer (a seam, so tests need no game). */
    interface Transport {
        boolean hasArbor(Player player);

        /** The wire version agreed with the player, 0 for none. */
        int uiVersion(Player player);

        boolean send(Player player, byte[] data);
    }

    static final int DEFAULT_MAX_OPEN = 1;
    /** Events a player may send per second before the server drops them (the client itself sends at most 10). */
    static final int EVENTS_PER_SECOND = 20;
    /** Screen messages the server sends one player per second. */
    static final int SENDS_PER_SECOND = 20;
    private static final long SECOND = 1_000_000_000L;
    private static final long LOG_EVERY = 5 * SECOND;

    /** Before the network layer installs the real one: no player has Arbor, so every open reports NO_ARBOR. */
    private static volatile ServerScreens active = new ServerScreens(new Transport() {
        @Override public boolean hasArbor(Player player) { return false; }
        @Override public int uiVersion(Player player) { return 0; }
        @Override public boolean send(Player player, byte[] data) { return false; }
    }, System::nanoTime, DEFAULT_MAX_OPEN);

    private final Transport transport;
    private final LongSupplier nanos;
    private final int maxOpen;
    private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
    private long droppedTotal;

    ServerScreens(Transport transport, LongSupplier nanos, int maxOpen) {
        this.transport = transport;
        this.nanos = nanos;
        this.maxOpen = Math.max(1, maxOpen);
    }

    static void install(ServerScreens screens) {
        active = screens;
    }

    static ServerScreens active() {
        return active;
    }

    /** How many events were dropped since start (tests, logs). */
    synchronized long dropped() {
        return droppedTotal;
    }

    /** A one-second window counter. */
    private static final class Window {
        private final int limit;
        private long start;
        private int count;

        Window(int limit) {
            this.limit = limit;
        }

        boolean allow(long now) {
            if (now - start >= SECOND || now < start) {
                start = now;
                count = 0;
            }
            return ++count <= limit;
        }
    }

    private static final class PlayerState {
        long nextId = 1;
        final Map<Long, Session> sessions = new LinkedHashMap<>();
        final Window events = new Window(EVENTS_PER_SECOND);
        final Window sends = new Window(SENDS_PER_SECOND);
        long lastLog = Long.MIN_VALUE;
        int suppressed;
    }

    private final class Session implements ScreenSession {
        final long id;
        final Player player;
        final ScreenEvents events;
        volatile Status status;
        Map<String, Node.Kind> ids = Map.of();
        long serverSeq;
        long lastEventSeq;

        Session(long id, Player player, ScreenEvents events, Status status) {
            this.id = id;
            this.player = player;
            this.events = events;
            this.status = status;
        }

        @Override public Player player() { return player; }

        @Override public Status status() { return status; }

        @Override public boolean setText(String fieldId, String text) {
            synchronized (ServerScreens.this) {
                return setTextLocked(fieldId, text);
            }
        }

        private boolean setTextLocked(String fieldId, String text) {
            if (fieldId == null || text == null || ids.get(fieldId) != Node.Kind.TEXT_FIELD) {
                if (status == Status.OPEN) {
                    throw new IllegalArgumentException("no text field with id " + fieldId + " (or null text)");
                }
                return false;
            }
            if (text.length() > UiLimits.MAX_FIELD_VALUE) {
                throw new IllegalArgumentException("text is over " + UiLimits.MAX_FIELD_VALUE + " characters");
            }
            return status == Status.OPEN && sendLimited(this, new UiWire.Update(id, ++serverSeq,
                    List.of(new UiWire.Change(fieldId, UiWire.Prop.TEXT, text))));
        }

        @Override public boolean replace(UiScreen screen) {
            synchronized (ServerScreens.this) {
                return replaceLocked(screen);
            }
        }

        private boolean replaceLocked(UiScreen screen) {
            if (screen == null) {
                throw new IllegalArgumentException("screen is null");
            }
            Map<String, Node.Kind> newIds = UiScreen.validate(screen.root());
            if (status != Status.OPEN) {
                return false;
            }
            UiWire.Node wire;
            try {
                wire = UiTrees.toWire(screen.root());
            } catch (UiWire.WireException e) {
                ModLoader.log("ui-server: replacement for screen " + id + " cannot be sent: " + e.getMessage());
                return false;
            }
            if (!sendLimited(this, new UiWire.Replace(id, ++serverSeq, wire))) {
                return false;
            }
            ids = newIds;
            return true;
        }

        @Override public void close() {
            synchronized (ServerScreens.this) {
                closeLocked();
            }
        }

        private void closeLocked() {
            if (status != Status.OPEN) {
                return;
            }
            send(this, new UiWire.Close(id, ++serverSeq));
            end(this, false);
        }
    }

    // ---- opening ----

    synchronized ScreenSession open(Player player, UiScreen screen, ScreenEvents events) {
        if (screen == null || events == null) {
            throw new IllegalArgumentException("screen and events must not be null");
        }
        UiScreen.validate(screen.root());
        if (!transport.hasArbor(player)) {
            return new Session(0, player, events, ScreenSession.Status.NO_ARBOR);
        }
        PlayerState st = players.computeIfAbsent(player.uuid(), k -> new PlayerState());
        if (transport.uiVersion(player) < 1) {
            return new Session(0, player, events, ScreenSession.Status.NO_UI_SUPPORT);
        }
        UiWire.Node wire;
        byte[] message;
        long id = st.nextId;
        try {
            wire = UiTrees.toWire(screen.root());
            message = UiWire.encode(new UiWire.Open(id, 1, screen.title(), wire));
        } catch (UiWire.WireException e) {
            ModLoader.log("ui-server: screen \"" + (screen.title().length() > 40 ? screen.title().substring(0, 40) + "..." : screen.title()) + "\" cannot be sent: " + e.getMessage());
            return new Session(0, player, events, ScreenSession.Status.REFUSED);
        }
        if (!st.sends.allow(nanos.getAsLong())) {
            return new Session(0, player, events, ScreenSession.Status.RATE_LIMITED);
        }
        while (st.sessions.size() >= maxOpen) {
            Session oldest = st.sessions.values().iterator().next();
            send(oldest, new UiWire.Close(oldest.id, ++oldest.serverSeq));
            end(oldest, true);
        }
        st.nextId = (id + 1) & 0xFFFFFFFFL;
        if (st.nextId == 0) {
            st.nextId = 1;
        }
        Session s = new Session(id, player, events, ScreenSession.Status.OPEN);
        s.serverSeq = 1;
        s.ids = UiScreen.validate(screen.root());
        st.sessions.put(id, s);
        if (!transport.send(player, message)) {
            st.sessions.remove(id);
            s.status = ScreenSession.Status.NO_ARBOR;
        }
        return s;
    }

    private boolean sendLimited(Session s, UiWire.ServerMessage m) {
        PlayerState st = players.get(s.player.uuid());
        if (st == null || !st.sends.allow(nanos.getAsLong())) {
            --s.serverSeq;
            return false;
        }
        return send(s, m);
    }

    private boolean send(Session s, UiWire.ServerMessage m) {
        try {
            return transport.send(s.player, UiWire.encode(m));
        } catch (UiWire.WireException e) {
            ModLoader.log("ui-server: message for screen " + s.id + " cannot be sent: " + e.getMessage());
            return false;
        }
    }

    /** Ends a session; {@code notify} runs the mod's onClose (everything but the mod's own close()). */
    private void end(Session s, boolean notify) {
        if (s.status != ScreenSession.Status.OPEN) {
            return;
        }
        s.status = ScreenSession.Status.CLOSED;
        PlayerState st = players.get(s.player.uuid());
        if (st != null) {
            st.sessions.remove(s.id);
        }
        if (notify) {
            try {
                s.events.onClose(s);
            } catch (Throwable t) {
                ModLoader.log("ui-server: onClose of screen " + s.id + " failed: " + t);
            }
        }
    }

    /** The player left: end every screen (the mod hears about it). */
    synchronized void playerLeft(UUID uuid) {
        PlayerState st = players.remove(uuid);
        if (st != null) {
            new ArrayList<>(st.sessions.values()).forEach(s -> end(s, true));
        }
    }

    // ---- events from the client ----

    /** Handles bytes from {@code arbor/uievent}. Never throws. */
    synchronized void fromClient(Player player, byte[] data) {
        PlayerState st = null;
        try {
            if (!transport.hasArbor(player)) {
                return; // before the hello: not ours to answer
            }
            st = players.computeIfAbsent(player.uuid(), k -> new PlayerState());
            if (!st.events.allow(nanos.getAsLong())) {
                drop(player, st, "too many events");
                return;
            }
            handle(player, st, data);
        } catch (Throwable t) {
            drop(player, st, "unexpected " + t);
        }
    }

    private void handle(Player player, PlayerState st, byte[] data) {
        if (data == null || data.length > UiWireLimits.MAX_TO_SERVER) {
            drop(player, st, "message of " + (data == null ? 0 : data.length) + " bytes");
            return;
        }
        UiWire.Event e;
        try {
            e = UiWire.decodeEvent(data);
        } catch (UiWire.WireException x) {
            drop(player, st, "malformed event: " + x.getMessage());
            return;
        }
        Session s = st.sessions.get(e.session());
        if (s == null || s.status != ScreenSession.Status.OPEN) {
            drop(player, st, "event for unknown or closed screen " + e.session());
            return;
        }
        if (e.seq() <= s.lastEventSeq) {
            drop(player, st, "event out of order (" + e.seq() + " after " + s.lastEventSeq + ")");
            return;
        }
        s.lastEventSeq = e.seq();
        switch (e.kind()) {
            case CLOSE -> end(s, true);
            case CLICK -> {
                if (!isKind(s, e.widgetId(), Node.Kind.BUTTON)) {
                    drop(player, st, "click on " + e.widgetId() + ", which is not a button of the screen");
                    return;
                }
                call(s, "click " + e.widgetId(), () -> s.events.onClick(s, e.widgetId()));
            }
            case SUBMIT -> {
                if (!isKind(s, e.widgetId(), Node.Kind.BUTTON)) {
                    drop(player, st, "submit from " + e.widgetId() + ", which is not a button of the screen");
                    return;
                }
                Map<String, String> fields = new HashMap<>();
                for (Map.Entry<String, String> f : e.fields().entrySet()) {
                    if (s.ids.get(f.getKey()) != Node.Kind.TEXT_FIELD) {
                        drop(player, st, "submit names " + f.getKey() + ", which is not a text field of the screen");
                        return;
                    }
                    fields.put(f.getKey(), clamp(f.getValue()));
                }
                call(s, "submit " + e.widgetId(), () -> s.events.onSubmit(s, e.widgetId(), Map.copyOf(fields)));
            }
            case CHANGE -> {
                if (!isKind(s, e.widgetId(), Node.Kind.TEXT_FIELD) || !(e.value() instanceof String v)) {
                    drop(player, st, "change of " + e.widgetId() + ", which is not a text field of the screen (or has no text)");
                    return;
                }
                String text = clamp(v);
                call(s, "change " + e.widgetId(), () -> s.events.onChange(s, e.widgetId(), text));
            }
        }
    }

    private static boolean isKind(Session s, String id, Node.Kind kind) {
        return id != null && s.ids.get(id) == kind;
    }

    private static String clamp(String v) {
        return v.length() > UiLimits.MAX_FIELD_VALUE ? v.substring(0, UiLimits.MAX_FIELD_VALUE) : v;
    }

    private static void call(Session s, String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            ModLoader.log("ui-server: handler for " + what + " on screen " + s.id + " failed: " + t);
        }
    }

    private void drop(Player player, PlayerState st, String why) {
        droppedTotal++;
        if (st == null) {
            return;
        }
        long now = nanos.getAsLong();
        if (st.lastLog == Long.MIN_VALUE || now - st.lastLog >= LOG_EVERY) {
            ModLoader.log("ui-server: dropped from " + safeName(player) + ": " + why
                    + (st.suppressed > 0 ? " (and " + st.suppressed + " more since the last line)" : ""));
            st.lastLog = now;
            st.suppressed = 0;
        } else {
            st.suppressed++;
        }
    }

    private static String safeName(Player p) {
        try {
            return p.name();
        } catch (RuntimeException e) {
            return String.valueOf(p.uuid());
        }
    }
}
