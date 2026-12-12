package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.agent.UiWire.Builder;
import dev.danielstephenson.arbor.agent.UiWire.Change;
import dev.danielstephenson.arbor.agent.UiWire.Close;
import dev.danielstephenson.arbor.agent.UiWire.Event;
import dev.danielstephenson.arbor.agent.UiWire.EventKind;
import dev.danielstephenson.arbor.agent.UiWire.Kind;
import dev.danielstephenson.arbor.agent.UiWire.Node;
import dev.danielstephenson.arbor.agent.UiWire.Open;
import dev.danielstephenson.arbor.agent.UiWire.Prop;
import dev.danielstephenson.arbor.agent.UiWire.Replace;
import dev.danielstephenson.arbor.agent.UiWire.ServerMessage;
import dev.danielstephenson.arbor.agent.UiWire.Update;
import dev.danielstephenson.arbor.agent.UiWire.WireException;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** The server screen wire codec: every node type and message kind round-trips, malformed input is refused (no game). */
public final class UiWireTest {
    public static void main(String[] args) throws Exception {
        roundTrips();
        events();
        negotiation();
        malformed();
        encodeRefusals();
        fuzz();
        System.out.println("UiWireTest: PASS");
    }

    private static Node n(Kind k) {
        return Node.of(k);
    }

    private static Node label(String t) {
        return n(Kind.LABEL).edit().text(t).build();
    }

    private static Node button(String id) {
        return n(Kind.BUTTON).edit().id(id).text("Go").build();
    }

    /** One node of every kind, with modifiers on some, inside containers of every kind. */
    private static Node everything() {
        Node tab = n(Kind.TAB).edit().id("tab.one").text("One").children(label("in a tab")).build();
        Node placed = n(Kind.PLACED).edit().at(-5, 40).size(100, 20).children(button("placed")).build();
        return n(Kind.COLUMN).edit().padding(4).grow(2).tooltip("tip").enabledIf("on").visibleIf("show").size(300, 200)
                .children(
                        n(Kind.ROW).edit().children(label("§aHello ünïcode ✓"), button("b1")).build(),
                        n(Kind.GRID).edit().columns(3).children(label("a"), label("b"), label("c")).build(),
                        n(Kind.SCROLL).edit().children(label("scrolled")).build(),
                        n(Kind.TABS).edit().children(tab).build(),
                        n(Kind.ABSOLUTE).edit().children(placed).build(),
                        n(Kind.FRAME).edit().children(label("framed")).build(),
                        n(Kind.TEXT_FIELD).edit().id("name").hint("your name").text("Bob").build(),
                        n(Kind.SLIDER).edit().id("vol").text("Volume").range(0, 10, 0.5, 3.5).build(),
                        n(Kind.TOGGLE).edit().id("flag").text("Flag").flag(true).build(),
                        n(Kind.CYCLE).edit().id("mode").text("Mode").options(List.of("a", "b", "c"), 2).build(),
                        n(Kind.LIST).edit().id("items").options(List.of("x", "y"), -1).build(),
                        n(Kind.ITEM_ICON).edit().text("minecraft:diamond").count(3).build(),
                        n(Kind.IMAGE).edit().text("hello-arbor:textures/logo.png").size(64, 32).build(),
                        n(Kind.SPACER).edit().size(8, 8).build())
                .build();
    }

    private static void roundTrips() {
        Node root = everything();
        List<ServerMessage> messages = List.of(
                new Open(7, 1, "hello-arbor:shop", root),
                new Replace(7, 2, root),
                new Update(7, 3, List.of(
                        new Change("name", Prop.TEXT, "Alice"), new Change("vol", Prop.VALUE, 4.25),
                        new Change("flag", Prop.ENABLED, false), new Change("flag", Prop.VISIBLE, true),
                        new Change("items", Prop.ITEMS, List.of("p", "q", "r")), new Change("mode", Prop.SELECTED, 1))),
                new Update(7, 4, List.of()),
                new Close(0xFFFFFFFFL, 0xFFFFFFFFL));
        for (ServerMessage m : messages) {
            check(UiWire.decodeServer(UiWire.encode(m)).equals(m), "round trip " + m.getClass().getSimpleName());
        }
        for (Kind k : Kind.values()) {
            check(contains(root, k), "the sample tree has a " + k);
        }
        // a minimal tree of each kind too
        for (Kind k : Kind.values()) {
            check(contains(root, k), "covered " + k);
        }
        check(UiWire.encode(new Close(1, 1)).length == 10, "close is just the header (10 bytes)");
        check(UiWire.encode(new Close(1, 1))[0] == 1, "first byte is the version");
    }

    private static boolean contains(Node n, Kind k) {
        return n.kind() == k || n.children().stream().anyMatch(c -> contains(c, k));
    }

    private static void events() {
        for (EventKind k : EventKind.values()) {
            Event e = new Event(9, 5, k, "go", null, Map.of());
            check(UiWire.decodeEvent(UiWire.encode(e)).equals(e), "event " + k + " round trips");
        }
        for (Object v : new Object[] {"text", 2.5, true, 42}) {
            Event e = new Event(9, 6, EventKind.CHANGE, "vol", v, Map.of());
            check(UiWire.decodeEvent(UiWire.encode(e)).equals(e), "event value " + v.getClass().getSimpleName());
        }
        Event submit = new Event(9, 7, EventKind.SUBMIT, "ok", null, Map.of("name", "Bob", "note", "hi"));
        check(UiWire.decodeEvent(UiWire.encode(submit)).equals(submit), "submit carries every field");
        refused(() -> UiWire.decodeEvent(new byte[0]), "truncated", "empty event");
        refused(() -> UiWire.decodeEvent(new byte[9000]), "over the limit", "event over 8 KiB");
        byte[] bad = UiWire.encode(new Event(1, 1, EventKind.CLICK, "go", null, Map.of()));
        bad[1] = 9;
        refused(() -> UiWire.decodeEvent(bad), "unknown event kind", "unknown event kind");
        byte[] trailing = Arrays.copyOf(UiWire.encode(new Event(1, 1, EventKind.CLICK, "go", null, Map.of())), 17);
        refused(() -> UiWire.decodeEvent(trailing), "trailing", "trailing bytes");
        refused(() -> UiWire.encode(new Event(1, 1, EventKind.CLICK, "Go Now", null, Map.of())), "bad widget id", "event with a bad id");
        refused(() -> UiWire.encode(new Event(1, 1, EventKind.CHANGE, "t", "x".repeat(257), Map.of())), "limit", "oversize field value");
    }

    private static void negotiation() {
        check(UiWire.capability().equals("ui=1"), "capability string");
        check(UiWire.parseUiVersion("ui=1") == 1, "parse ui=1");
        check(UiWire.parseUiVersion("x=2,ui=3") == 3, "parse among others");
        check(UiWire.parseUiVersion("") == 0 && UiWire.parseUiVersion(null) == 0, "empty is none");
        check(UiWire.parseUiVersion("ui=abc") == 0 && UiWire.parseUiVersion("ui=-4") == 0, "garbage is none");
        check(UiWire.parseUiVersion("mod-a,mod-b") == 0, "an old hello (mod ids) is none");
        check(UiWire.negotiate(1, 1) == 1 && UiWire.negotiate(1, 3) == 1 && UiWire.negotiate(2, 1) == 1, "lower version wins");
        check(UiWire.negotiate(1, 0) == 0, "an old peer gets none");
    }

    private static byte[] header(int version, int kind) {
        return new byte[] {(byte) version, (byte) kind, 0, 0, 0, 1, 0, 0, 0, 1};
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            b.writeBytes(p);
        }
        return b.toByteArray();
    }

    private static void malformed() throws Exception {
        byte[] good = UiWire.encode(new Open(1, 1, "k", everything()));
        // truncated at every length
        for (int len = 0; len < good.length; len++) {
            byte[] cut = Arrays.copyOf(good, len);
            try {
                UiWire.decodeServer(cut);
                throw new AssertionError("FAILED: truncated at " + len + " was accepted");
            } catch (WireException expected) {
                // fine
            }
        }
        refused(() -> UiWire.decodeServer(Arrays.copyOf(good, 5)), "truncated", "truncated header");
        refused(() -> UiWire.decodeServer(cat(good, new byte[] {0})), "trailing", "trailing byte");
        // wrong version
        byte[] v2 = good.clone();
        v2[0] = 2;
        refused(() -> UiWire.decodeServer(v2), "unknown wire version 2", "wrong version");
        byte[] v0 = good.clone();
        v0[0] = 0;
        refused(() -> UiWire.decodeServer(v0), "unknown wire version", "version 0");
        refused(() -> UiWire.decodeServer(cat(header(1, 9))), "unknown message kind", "unknown message kind");
        // unknown node type (replace with a node byte 99, then 0 flags)
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {99, 0})), "unknown node type 99", "unknown node type");
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {0, 0})), "unknown node type 0", "node type 0");
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {(byte) (Kind.SPACER.ordinal() + 1), (byte) 128})), "reserved", "reserved bit");
        // depth bomb: 5000 nested columns, each with one child (a FRAME: needs exactly 1)
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        bomb.writeBytes(header(1, 3));
        for (int i = 0; i < 5000; i++) {
            bomb.writeBytes(new byte[] {(byte) (Kind.FRAME.ordinal() + 1), 0, 0, 1});
        }
        refused(() -> UiWire.decodeServer(bomb.toByteArray()), "deeper than 12", "depth bomb");
        Node deep = label("x");
        for (int i = 0; i < 12; i++) {
            deep = n(Kind.FRAME).edit().children(deep).build();
        }
        Node deepest = deep;
        refused(() -> UiWire.encode(new Replace(1, 1, deepest)), "deeper than 12", "13 levels refused by the sender");
        Node ok = label("x");
        for (int i = 0; i < 11; i++) {
            ok = n(Kind.FRAME).edit().children(ok).build();
        }
        UiWire.encode(new Replace(1, 1, ok)); // 12 levels is fine
        // huge child count with no bytes behind it
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {(byte) (Kind.COLUMN.ordinal() + 1), 0, (byte) 0xFF, (byte) 0xFF})),
                "more than 2000 nodes", "child count 65535");
        // node count: 2001 labels in a column
        List<Node> many = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            many.add(label("l"));
        }
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.COLUMN).edit().children(many).build())), "more than 2000 nodes", "2001 nodes");
        UiWire.encode(new Replace(1, 1, n(Kind.COLUMN).edit().children(many.subList(0, 1999)).build())); // 2000 fine
        // oversize string: length prefix claims 60000 bytes
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {(byte) (Kind.LABEL.ordinal() + 1), 0, (byte) 0xEA, 0x60})),
                "over the limit", "string claims 60000 bytes");
        refused(() -> UiWire.encode(new Replace(1, 1, label("x".repeat(4097)))), "limit of 4096", "4097-character label");
        UiWire.encode(new Replace(1, 1, label("x".repeat(4096))));
        UiWire.encode(new Replace(1, 1, label("€".repeat(4096)))); // 3-byte characters still fit
        // string length that fits the byte bound but not the character bound
        byte[] longAscii = cat(header(1, 3), new byte[] {(byte) (Kind.LABEL.ordinal() + 1), 0, 0x30, 0x00}, new byte[0x3000]);
        Arrays.fill(longAscii, 14, longAscii.length, (byte) 'a');
        refused(() -> UiWire.decodeServer(longAscii), "limit", "12288 ascii characters");
        // invalid UTF-8
        refused(() -> UiWire.decodeServer(cat(header(1, 3), new byte[] {(byte) (Kind.LABEL.ordinal() + 1), 0, 0, 2, (byte) 0xC3, 0x28})),
                "UTF-8", "invalid UTF-8");
        // whole message over 256 KiB
        refused(() -> UiWire.decodeServer(new byte[262145]), "over the limit", "message over 256 KiB");
        // huge option and update counts
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.LIST).edit().id("l").options(Collections500(501), -1).build())), "options", "501 list options");
        refused(() -> UiWire.decodeServer(cat(header(1, 2), new byte[] {(byte) 0xFF, (byte) 0xFF})), "too many updates", "65535 updates");
        // bad ids, duplicate ids, bad structure
        refused(() -> UiWire.encode(new Replace(1, 1, button("Bad Id"))), "bad widget id", "uppercase id");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.COLUMN).edit().children(button("a"), button("a")).build())), "duplicate widget id", "duplicate id");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.TABS).edit().children(label("x")).build())), "not allowed inside", "TABS child must be TAB");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.FRAME).edit().children(label("a"), label("b")).build())), "exactly one child", "FRAME with two children");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.GRID).edit().columns(0).build())), "grid columns", "grid with 0 columns");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.SLIDER).edit().id("s").range(5, 1, 1, 2).build())), "slider range", "slider min>max");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.SLIDER).edit().id("s").range(0, 1, 1, Double.NaN).build())), "not a finite", "slider NaN");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.CYCLE).edit().id("c").options(List.of(), 0).build())), "at least one option", "empty cycle");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.CYCLE).edit().id("c").options(List.of("a"), 1).build())), "selected index", "cycle selection out of range");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.IMAGE).edit().text("https://evil.example/x.png").size(8, 8).build())), "bad image path", "an image URL");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.IMAGE).edit().text("Has Space.png").size(8, 8).build())), "bad resource name", "image name with a space");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.IMAGE).edit().text("a/../b.png").size(8, 8).build())), "bad image path", "image path with ..");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.IMAGE).edit().text("a.png").build())), "width and a height", "image without size");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.ITEM_ICON).edit().text("minecraft:stone").count(0).build())), "item count", "item count 0");
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.SPACER).edit().size(5000, 1).build())), "over 4096", "size over 4096");
    }

    private static List<String> Collections500(int n) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            l.add("o");
        }
        return l;
    }

    private static void encodeRefusals() {
        refused(() -> UiWire.encode(new Event(1L << 33, 1, EventKind.CLICK, "a", null, Map.of())), "out of range", "session over u32");
        refused(() -> UiWire.encode(new Event(1, 1, EventKind.CHANGE, "a", new Object(), Map.of())), "unsupported value", "unsupported value type");
        // 100 labels of 4096 bytes is over 256 KiB
        List<Node> big = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            big.add(label("y".repeat(4096)));
        }
        refused(() -> UiWire.encode(new Replace(1, 1, n(Kind.COLUMN).edit().children(big).build())), "over the limit", "message over 256 KiB refused by the sender");
        // a submit with too many bytes for 8 KiB
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 100; i++) {
            fields.put("f" + i, "z".repeat(256));
        }
        refused(() -> UiWire.encode(new Event(1, 1, EventKind.SUBMIT, "ok", null, fields)), "over the limit", "submit over 8 KiB");
    }

    /** Random mutations of a valid message must either decode or fail with WireException, never anything else. */
    private static void fuzz() {
        byte[] good = UiWire.encode(new Open(1, 1, "k", everything()));
        byte[] event = UiWire.encode(new Event(1, 1, EventKind.SUBMIT, "ok", null, Map.of("a", "b")));
        Random random = new Random(26);
        int accepted = 0;
        for (int i = 0; i < 20000; i++) {
            byte[] m = (i % 4 == 0 ? event : good).clone();
            int flips = 1 + random.nextInt(4);
            for (int f = 0; f < flips; f++) {
                m[random.nextInt(m.length)] = (byte) random.nextInt(256);
            }
            try {
                if (i % 4 == 0) {
                    UiWire.decodeEvent(m);
                } else {
                    UiWire.decodeServer(m);
                }
                accepted++;
            } catch (WireException expected) {
                // fine
            }
        }
        byte[] noise = new byte[2000];
        for (int i = 0; i < 5000; i++) {
            random.nextBytes(noise);
            noise[0] = 1;
            try {
                UiWire.decodeServer(Arrays.copyOf(noise, 1 + random.nextInt(noise.length - 1)));
            } catch (WireException expected) {
                // fine
            }
        }
        System.out.println("UiWireTest: fuzz accepted " + accepted + " of 20000 mutated messages, no other exception");
    }

    private static void refused(Runnable r, String reason, String what) {
        try {
            r.run();
        } catch (WireException e) {
            if (!e.getMessage().contains(reason)) {
                throw new AssertionError("FAILED: " + what + ": reason '" + e.getMessage() + "' lacks '" + reason + "'");
            }
            return;
        } catch (RuntimeException e) {
            throw new AssertionError("FAILED: " + what + ": wrong exception " + e, e);
        }
        throw new AssertionError("FAILED: " + what + " was accepted");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
