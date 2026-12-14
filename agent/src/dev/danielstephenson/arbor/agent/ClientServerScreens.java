package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.UiHandle;
import dev.danielstephenson.arbor.api.UiScreen;
import dev.danielstephenson.arbor.api.UiState;
import java.util.HashMap;
import java.util.Map;

/**
 * Server-driven screens (milestone U3b), client side. {@code arbor/ui} messages build, update, replace and close one
 * screen through the same {@link UiScreens} builder as {@code Client.openScreen}; button presses go back on
 * {@code arbor/uievent}. Everything runs on the client thread. A message that cannot be decoded or shown closes the
 * screen and tells the server so; the client never trusts the server's input more than the wire limits allow.
 */
final class ClientServerScreens {
    /** Events sent per second at most (the server drops above twice this). */
    static final int EVENTS_PER_SECOND = 10;
    private static final long SECOND = 1_000_000_000L;
    private static final int MAX_TITLE = 80;

    private final ClientAccess client;
    private final Networking network;

    private UiHandle handle;
    private long session;
    private long lastServerSeq;
    /** The title the server gave in Open, kept for its Replace messages (which carry none). */
    private String title = "Server screen";
    private long clientSeq;
    private Map<String, Node.Kind> ids = Map.of();
    private long windowStart;
    private int windowCount;

    ClientServerScreens(ClientAccess client, Networking network) {
        this.client = client;
        this.network = network;
    }

    /** One {@code arbor/ui} message. Never throws. */
    synchronized void receive(byte[] data) {
        try {
            UiWire.ServerMessage m = UiWire.decodeServer(data);
            switch (m) {
                case UiWire.Open o -> open(o);
                case UiWire.Update u -> update(u);
                case UiWire.Replace r -> replace(r);
                case UiWire.Close c -> {
                    if (current(c.session(), c.seq())) {
                        closeScreen();
                        ModLoader.log("ui-client: server screen closed by the server");
                        reset();
                    }
                }
            }
        } catch (UiWire.WireException e) {
            ModLoader.log("ui-client: refused a screen message: " + e.getMessage());
            fail(data);
        } catch (Throwable t) {
            ModLoader.log("ui-client: could not show the server's screen: " + t);
            fail(data);
        }
    }

    /** Once per client tick: tells the server when the player closed the screen (Escape, another screen). */
    synchronized void tick() {
        if (handle == null) {
            return;
        }
        if (network.serverUiVersion() < 1) {
            reset();
            return;
        }
        if (client.screens().ui().presence(handle) == UiScreens.Presence.GONE) {
            long id = session;
            reset();
            sendEvent(new UiWire.Event(id, ++clientSeq, UiWire.EventKind.CLOSE, "screen", null, Map.of()), false);
        }
    }

    /** Back on the title screen: the server is gone. */
    synchronized void disconnected() {
        reset();
        clientSeq = 0;
    }

    private void reset() {
        handle = null;
        session = 0;
        lastServerSeq = 0;
        title = "Server screen";
        ids = Map.of();
    }

    private boolean current(long id, long seq) {
        if (handle == null || id != session || seq <= lastServerSeq) {
            return false;
        }
        lastServerSeq = seq;
        return true;
    }

    /** Closes the server's own screen, never another one (a mod's screen, the Mods menu). */
    private void closeScreen() {
        if (handle != null) {
            client.screens().closeUi(client.minecraft(), handle);
        }
    }

    private void open(UiWire.Open o) {
        Object mc = client.minecraft();
        if (!client.screens().freeForServerScreen(mc, handle)) {
            ModLoader.log("ui-client: not opening the server's screen " + o.screenKey() + ": another screen is showing");
            sendEvent(new UiWire.Event(o.session(), 1, UiWire.EventKind.CLOSE, "screen", null, Map.of()), false);
            return;
        }
        Node root = UiTrees.fromWire(o.root());
        UiScreen spec = spec(o.session(), o.screenKey(), root);
        closeScreen(); // the server replaced its own screen; do not return to the old one
        reset();
        session = o.session();
        lastServerSeq = o.seq();
        title = o.screenKey();
        ids = UiScreen.validate(root);
        handle = client.screens().ui().open(mc, spec, client::client, client::onClientThread);
        ModLoader.log("ui-client: opened server screen " + o.screenKey());
    }

    private void update(UiWire.Update u) {
        if (!current(u.session(), u.seq())) {
            return;
        }
        UiState state = handle.state();
        for (UiWire.Change c : u.changes()) {
            if (c.prop() == UiWire.Prop.TEXT && c.value() instanceof String text && ids.get(c.widgetId()) == Node.Kind.TEXT_FIELD) {
                state.set(c.widgetId(), text);
            } else {
                ModLoader.log("ui-client: ignored an update of " + c.widgetId() + " (" + c.prop() + "), this client only sets text of text fields");
            }
        }
    }

    private void replace(UiWire.Replace r) {
        if (!current(r.session(), r.seq())) {
            return;
        }
        if (client.screens().ui().presence(handle) == UiScreens.Presence.GONE) {
            return; // the player left the screen; tick() tells the server
        }
        Node root = UiTrees.fromWire(r.root());
        Map<String, Node.Kind> newIds = UiScreen.validate(root);
        UiScreen spec = spec(r.session(), title, root); // the wire's Replace has no title: keep the one from Open
        ids = newIds;
        client.screens().ui().respec(handle, spec);
    }

    private UiScreen spec(long id, String key, Node root) {
        String title = key == null || key.isBlank() ? "Server screen" : key.length() > MAX_TITLE ? key.substring(0, MAX_TITLE) : key;
        UiScreen.Builder b = UiScreen.builder(title).root(root);
        UiScreen.validate(root).forEach((widget, kind) -> {
            if (kind == Node.Kind.BUTTON) {
                b.onClick(widget, (c, state) -> pressed(id, widget, state));
            }
        });
        return b.build();
    }

    private void pressed(long id, String button, UiState state) {
        if (id != session) {
            return;
        }
        Map<String, String> fields = new HashMap<>();
        state.snapshot().forEach((k, v) -> {
            if (ids.get(k) == Node.Kind.TEXT_FIELD) {
                fields.put(k, v);
            }
        });
        UiWire.EventKind kind = fields.isEmpty() ? UiWire.EventKind.CLICK : UiWire.EventKind.SUBMIT;
        sendEvent(new UiWire.Event(id, ++clientSeq, kind, button, null, fields), true);
    }

    private void sendEvent(UiWire.Event e, boolean limited) {
        if (limited) {
            long now = System.nanoTime();
            if (now - windowStart >= SECOND) {
                windowStart = now;
                windowCount = 0;
            }
            if (++windowCount > EVENTS_PER_SECOND) {
                return;
            }
        }
        try {
            network.sendToServer(Networking.UI_EVENT, UiWire.encode(e));
        } catch (UiWire.WireException x) {
            ModLoader.log("ui-client: event not sent: " + x.getMessage());
        }
    }

    /** A message that failed: close what is showing and tell the server (session from the header when it has one). */
    private void fail(byte[] data) {
        long id = session;
        if (data != null && data.length >= 6) {
            id = ((data[2] & 0xFFL) << 24) | ((data[3] & 0xFFL) << 16) | ((data[4] & 0xFFL) << 8) | (data[5] & 0xFFL);
        }
        try {
            if (handle != null && id == session) {
                closeScreen();
            }
        } catch (Throwable t) {
            ModLoader.log("ui-client: could not close the screen: " + t);
        }
        if (id == session) {
            reset();
        }
        sendEvent(new UiWire.Event(id, ++clientSeq, UiWire.EventKind.CLOSE, "screen", null, Map.of()), false);
    }
}
