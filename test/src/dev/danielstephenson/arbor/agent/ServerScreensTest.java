package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.agent.UiWire.Event;
import dev.danielstephenson.arbor.agent.UiWire.EventKind;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.ScreenEvents;
import dev.danielstephenson.arbor.api.ScreenSession;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiScreen;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server screen sessions and the checks on hostile client events, with a fake transport and clock (no game). */
public final class ServerScreensTest {
    private static long now;
    private static boolean arbor = true;
    private static int version = 1;
    private static final List<byte[]> sent = new ArrayList<>();
    private static final List<String> calls = new ArrayList<>();

    private static final ServerScreens.Transport TRANSPORT = new ServerScreens.Transport() {
        @Override public boolean hasArbor(Player p) { return arbor; }
        @Override public int uiVersion(Player p) { return version; }
        @Override public boolean send(Player p, byte[] data) { sent.add(data); return true; }
    };

    private static final ScreenEvents EVENTS = new ScreenEvents() {
        @Override public void onClick(ScreenSession s, String id) { calls.add("click " + id); }
        @Override public void onChange(ScreenSession s, String id, String v) { calls.add("change " + id + "=" + v.length()); }
        @Override public void onSubmit(ScreenSession s, String id, Map<String, String> f) { calls.add("submit " + id + " " + new java.util.TreeMap<>(f)); }
        @Override public void onClose(ScreenSession s) { calls.add("closed"); }
    };

    private static Player player(String name) {
        UUID uuid = UUID.nameUUIDFromBytes(name.getBytes());
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class}, (p, m, a) ->
                switch (m.getName()) {
                    case "uuid" -> uuid;
                    case "name", "toString" -> name;
                    case "hashCode" -> uuid.hashCode();
                    case "equals" -> p == a[0];
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static UiScreen screen() {
        return UiScreen.builder("test").root(Ui.column(Ui.label("hi"), Ui.textField("name", "", ""), Ui.button("go", "Go"))).build();
    }

    private static ServerScreens fresh(int maxOpen) {
        now = 1_000_000_000_000L;
        arbor = true;
        version = 1;
        sent.clear();
        calls.clear();
        return new ServerScreens(TRANSPORT, () -> now, maxOpen);
    }

    private static byte[] ev(long session, long seq, EventKind kind, String id, Object value, Map<String, String> fields) {
        return UiWire.encode(new Event(session, seq, kind, id, value, fields));
    }

    public static void main(String[] args) {
        opening();
        events();
        hostile();
        rates();
        lifecycle();
        System.out.println("ServerScreensTest: PASS");
    }

    private static void opening() {
        Player p = player("Ann");
        ServerScreens s = fresh(1);
        ScreenSession a = s.open(p, screen(), EVENTS);
        check(a.status() == ScreenSession.Status.OPEN && a.isOpen(), "open gives an open session");
        check(sent.size() == 1 && UiWire.decodeServer(sent.get(0)) instanceof UiWire.Open o && o.screenKey().equals("test")
                && o.session() == 1, "the open message names the screen and session 1");
        arbor = false;
        check(s.open(p, screen(), EVENTS).status() == ScreenSession.Status.NO_ARBOR, "no Arbor on the client: status, no exception");
        arbor = true;
        version = 0;
        check(s.open(p, screen(), EVENTS).status() == ScreenSession.Status.NO_UI_SUPPORT, "no UI support: status, no exception");
        check(sent.size() == 1, "nothing is sent to a client that cannot show it");
        version = 1;
        refused(() -> s.open(p, null, EVENTS), "null screen");
        refused(() -> s.open(p, screen(), null), "null events");
        ScreenSession big = s.open(p, UiScreen.builder("x".repeat(5000)).root(Ui.label("a")).build(), EVENTS);
        check(big.status() == ScreenSession.Status.REFUSED, "a screen the wire refuses gives REFUSED");
        int before = sent.size();
        ScreenSession slider = s.open(p, UiScreen.builder("s").root(Ui.slider("v", "Volume", 0, 10, 1, 5)).build(), EVENTS);
        check(slider.status() == ScreenSession.Status.REFUSED && sent.size() == before,
                "a client-only widget (slider) is refused, not sent, and does not throw");
    }

    private static void events() {
        Player p = player("Bob");
        ServerScreens s = fresh(1);
        ScreenSession a = s.open(p, screen(), EVENTS);
        s.fromClient(p, ev(1, 1, EventKind.CLICK, "go", null, Map.of()));
        s.fromClient(p, ev(1, 2, EventKind.CHANGE, "name", "x".repeat(256), Map.of()));
        s.fromClient(p, ev(1, 3, EventKind.SUBMIT, "go", null, Map.of("name", "Zed")));
        check(calls.equals(List.of("click go", "change name=256", "submit go {name=Zed}")), "valid events reach the mod: " + calls);
        check(a.setText("name", "Neo") && UiWire.decodeServer(sent.get(sent.size() - 1)) instanceof UiWire.Update u
                && u.changes().get(0).value().equals("Neo"), "setText sends an update");
        refused(() -> a.setText("go", "x"), "setText on a button");
        refused(() -> a.setText("nope", "x"), "setText on an unknown id");
        UiScreen two = UiScreen.builder("two").root(Ui.column(Ui.button("other", "Other"))).build();
        check(!a.replace(UiScreen.builder("s").root(Ui.slider("v", "Volume", 0, 10, 1, 5)).build()) && a.isOpen(),
                "a replacement with a client-only widget is refused and the screen stays open");
        check(a.replace(two), "replace sends the new tree");
        s.fromClient(p, ev(1, 4, EventKind.CLICK, "go", null, Map.of()));
        s.fromClient(p, ev(1, 5, EventKind.CLICK, "other", null, Map.of()));
        check(calls.size() == 4 && calls.get(3).equals("click other"), "after replace only the new buttons count: " + calls);
        s.fromClient(p, ev(1, 6, EventKind.CLOSE, "screen", null, Map.of()));
        check(calls.get(4).equals("closed") && a.status() == ScreenSession.Status.CLOSED, "a close event ends the screen and tells the mod");
        s.fromClient(p, ev(1, 7, EventKind.CLICK, "other", null, Map.of()));
        check(calls.size() == 5, "no events after the close");
    }

    private static void hostile() {
        Player p = player("Eve");
        ServerScreens s = fresh(1);
        s.open(p, screen(), EVENTS);
        long before = s.dropped();
        s.fromClient(p, ev(99, 1, EventKind.CLICK, "go", null, Map.of()));
        s.fromClient(p, ev(1, 1, EventKind.CLICK, "ghost", null, Map.of()));
        s.fromClient(p, ev(1, 2, EventKind.CLICK, "name", null, Map.of()));
        s.fromClient(p, ev(1, 3, EventKind.CHANGE, "go", "x", Map.of()));
        s.fromClient(p, ev(1, 4, EventKind.CHANGE, "name", 5.0, Map.of()));
        s.fromClient(p, ev(1, 5, EventKind.SUBMIT, "go", null, Map.of("go", "x")));
        s.fromClient(p, ev(1, 6, EventKind.SUBMIT, "name", null, Map.of()));
        s.fromClient(p, new byte[9000]);
        s.fromClient(p, new byte[0]);
        s.fromClient(p, null);
        s.fromClient(p, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11});
        byte[] bytes = ev(1, 9, EventKind.CLICK, "go", null, Map.of());
        s.fromClient(p, java.util.Arrays.copyOf(bytes, bytes.length - 2));
        check(calls.isEmpty(), "forged events never reach the mod: " + calls);
        check(s.dropped() - before == 12, "each forged event was counted as dropped: " + (s.dropped() - before));
        s.fromClient(p, ev(1, 20, EventKind.CLICK, "go", null, Map.of()));
        s.fromClient(p, ev(1, 20, EventKind.CLICK, "go", null, Map.of()));
        s.fromClient(p, ev(1, 19, EventKind.CLICK, "go", null, Map.of()));
        check(calls.equals(List.of("click go")), "a replayed or older sequence number is dropped: " + calls);
        arbor = false;
        s.fromClient(p, ev(1, 30, EventKind.CLICK, "go", null, Map.of()));
        check(calls.size() == 1, "a player that never said hello gets no events");
        arbor = true;
        s.fromClient(player("Nobody"), ev(1, 1, EventKind.CLICK, "go", null, Map.of()));
        check(calls.size() == 1, "events from a player with no screen are dropped");
    }

    private static void rates() {
        Player p = player("Flo");
        ServerScreens s = fresh(1);
        ScreenSession a = s.open(p, screen(), EVENTS);
        for (int i = 1; i <= 100; i++) {
            s.fromClient(p, ev(1, i, EventKind.CLICK, "go", null, Map.of()));
        }
        check(calls.size() == ServerScreens.EVENTS_PER_SECOND, "only " + ServerScreens.EVENTS_PER_SECOND + " events a second get through: " + calls.size());
        now += 2_000_000_000L;
        s.fromClient(p, ev(1, 101, EventKind.CLICK, "go", null, Map.of()));
        check(calls.size() == ServerScreens.EVENTS_PER_SECOND + 1, "the next second starts fresh");
        int ok = 0;
        for (int i = 0; i < 100; i++) {
            if (a.setText("name", "n" + i)) {
                ok++;
            }
        }
        check(ok < 100 && ok >= ServerScreens.SENDS_PER_SECOND - 2, "sends to one player are limited: " + ok);
    }

    private static void lifecycle() {
        Player p = player("Gus");
        ServerScreens s = fresh(1);
        ScreenSession a = s.open(p, screen(), EVENTS);
        ScreenSession b = s.open(p, screen(), EVENTS);
        check(a.status() == ScreenSession.Status.CLOSED && b.isOpen(), "a newer screen past the cap closes the older one");
        check(calls.equals(List.of("closed")), "the older screen's mod hears about it");
        check(UiWire.decodeServer(sent.get(sent.size() - 2)) instanceof UiWire.Close c && c.session() == 1, "the old screen is closed on the client");
        calls.clear();
        b.close();
        check(b.status() == ScreenSession.Status.CLOSED && calls.isEmpty(), "close() by the mod does not call onClose");
        check(UiWire.decodeServer(sent.get(sent.size() - 1)) instanceof UiWire.Close, "close() tells the client");
        check(!b.setText("name", "x") && !b.replace(screen()), "a closed screen takes no updates");
        ScreenSession c = s.open(p, screen(), EVENTS);
        s.playerLeft(p.uuid());
        check(c.status() == ScreenSession.Status.CLOSED && calls.equals(List.of("closed")), "a leaving player's screens end");
        // a handler that throws never escapes, and the screen stays open
        ScreenEvents boom = new ScreenEvents() {
            @Override public void onClick(ScreenSession x, String id) { throw new IllegalStateException("boom"); }
        };
        ScreenSession d = s.open(p, screen(), boom);
        s.fromClient(p, ev(d == null ? 0 : 3, 1, EventKind.CLICK, "go", null, Map.of()));
        check(d.isOpen(), "a failing handler leaves the screen open");
        ServerScreens many = fresh(3);
        for (int i = 0; i < 5; i++) {
            many.open(p, screen(), EVENTS);
            now += SECOND_NS;
        }
        long open = calls.size();
        check(open == 2, "with a cap of 3, five opens close two: " + open);
    }

    private static final long SECOND_NS = 1_000_000_000L;

    private static void refused(Runnable r, String what) {
        try {
            r.run();
        } catch (IllegalArgumentException e) {
            return;
        }
        throw new AssertionError("FAILED: no IllegalArgumentException for " + what);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
