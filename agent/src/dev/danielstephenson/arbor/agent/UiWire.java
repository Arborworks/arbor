package dev.danielstephenson.arbor.agent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The binary wire codec of server-driven screens (docs/design/ui-track.md section 3.3): the {@code arbor/ui}
 * messages (server to client: open, update, replace, close) and the {@code arbor/uievent} messages (client to
 * server: click, change, submit, close). Plain data in, plain data out: no game types, no code, no scripting.
 *
 * <p>Every decode is bounded by {@link UiWireLimits} while it reads, so malformed or hostile input fails fast
 * with a {@link WireException} naming the reason, never an out-of-memory, a stack overflow or a hang. Every
 * encode is checked by decoding the result again, so a sender cannot emit what a receiver would refuse.
 */
final class UiWire {
    private UiWire() {}

    /** A message that is malformed, over a limit, or of a version or type this build does not know. */
    static final class WireException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        WireException(String message) {
            super(message);
        }
    }

    // ---- values ----

    /** The node types. The wire byte is {@code ordinal() + 1}; new types bump the format version. */
    enum Kind {
        COLUMN, ROW, GRID, SCROLL, TABS, TAB, ABSOLUTE, PLACED, FRAME, LABEL, BUTTON, TEXT_FIELD, SLIDER, TOGGLE,
        CYCLE, LIST, ITEM_ICON, IMAGE, SPACER
    }

    /**
     * One node of a screen tree. Which fields count depends on {@link #kind}; the rest stay at their defaults
     * (see {@link #of}). {@code id} is a widget id (also a tab id), {@code text} the label, tab title, item id
     * or image path, {@code hint} a text field's hint, {@code options} the entries of a cycle or list.
     * {@code x}/{@code y} are the position of a PLACED child, {@code width}/{@code height} its size (also a fixed
     * size modifier, and the required size of an IMAGE).
     */
    record Node(Kind kind, String id, String text, String hint, int columns, int width, int height, int grow,
                int padding, String tooltip, String enabledIf, String visibleIf, double min, double max, double step,
                double value, boolean flag, List<String> options, int selected, int count, int x, int y,
                List<Node> children) {
        Node {
            options = List.copyOf(options);
            children = List.copyOf(children);
        }

        static Node of(Kind kind) {
            return new Node(kind, "", "", "", 0, 0, 0, 0, 0, "", "", "", 0, 0, 0, 0, false, List.of(), 0, 0, 0, 0,
                    List.of());
        }

        Builder edit() {
            return new Builder(this);
        }
    }

    /** Copy-and-change helper for {@link Node} (the record has too many fields for withers). */
    static final class Builder {
        private Kind kind;
        private String id, text, hint, tooltip, enabledIf, visibleIf;
        private int columns, width, height, grow, padding, selected, count, x, y;
        private double min, max, step, value;
        private boolean flag;
        private List<String> options;
        private List<Node> children;

        Builder(Node n) {
            kind = n.kind; id = n.id; text = n.text; hint = n.hint; tooltip = n.tooltip; enabledIf = n.enabledIf;
            visibleIf = n.visibleIf; columns = n.columns; width = n.width; height = n.height; grow = n.grow;
            padding = n.padding; selected = n.selected; count = n.count; x = n.x; y = n.y; min = n.min; max = n.max;
            step = n.step; value = n.value; flag = n.flag; options = n.options; children = n.children;
        }

        Builder id(String v) { id = v; return this; }
        Builder text(String v) { text = v; return this; }
        Builder hint(String v) { hint = v; return this; }
        Builder tooltip(String v) { tooltip = v; return this; }
        Builder enabledIf(String v) { enabledIf = v; return this; }
        Builder visibleIf(String v) { visibleIf = v; return this; }
        Builder columns(int v) { columns = v; return this; }
        Builder size(int w, int h) { width = w; height = h; return this; }
        Builder grow(int v) { grow = v; return this; }
        Builder padding(int v) { padding = v; return this; }
        Builder range(double lo, double hi, double st, double v) { min = lo; max = hi; step = st; value = v; return this; }
        Builder flag(boolean v) { flag = v; return this; }
        Builder options(List<String> v, int sel) { options = v; selected = sel; return this; }
        Builder count(int v) { count = v; return this; }
        Builder at(int px, int py) { x = px; y = py; return this; }
        Builder children(Node... v) { children = List.of(v); return this; }
        Builder children(List<Node> v) { children = v; return this; }

        Node build() {
            return new Node(kind, id, text, hint, columns, width, height, grow, padding, tooltip, enabledIf,
                    visibleIf, min, max, step, value, flag, options, selected, count, x, y, children);
        }
    }

    /** What an update changes. The wire byte is {@code ordinal() + 1}. */
    enum Prop { TEXT, VALUE, ENABLED, VISIBLE, ITEMS, SELECTED }

    /** One change of an update: TEXT String, VALUE Double, ENABLED/VISIBLE Boolean, ITEMS List of String, SELECTED Integer. */
    record Change(String widgetId, Prop prop, Object value) {}

    /** What a client event is. The wire byte is {@code ordinal() + 1}. */
    enum EventKind { CLICK, CHANGE, SUBMIT, CLOSE }

    /** Server to client messages; {@code session} is a u32 and {@code seq} a u32 counter that orders them. */
    sealed interface ServerMessage permits Open, Update, Replace, Close {
        long session();
        long seq();
    }

    record Open(long session, long seq, String screenKey, Node root) implements ServerMessage {}

    record Update(long session, long seq, List<Change> changes) implements ServerMessage {
        public Update {
            changes = List.copyOf(changes);
        }
    }

    record Replace(long session, long seq, Node root) implements ServerMessage {}

    record Close(long session, long seq) implements ServerMessage {}

    /**
     * A client event. {@code value} is {@code null}, a String, Double, Boolean or Integer; {@code fields} is
     * the id to text map of every field, set on SUBMIT only (empty otherwise).
     */
    record Event(long session, long seq, EventKind kind, String widgetId, Object value, Map<String, String> fields) {
        public Event {
            fields = Map.copyOf(fields);
        }
    }

    // ---- hello capability ----

    /** The capability entry a hello carries for this build: {@code ui=1}. */
    static String capability() {
        return "ui=" + UiWireLimits.VERSION;
    }

    /** The highest {@code ui} version in a capability string ({@code "ui=1,other=3"}), 0 when absent or unreadable. */
    static int parseUiVersion(String caps) {
        if (caps == null || caps.length() > FeaturePolicies.MAX_CAPS_BYTES) {
            return 0;
        }
        for (String part : caps.split(",")) {
            if (part.startsWith("ui=")) {
                try {
                    int v = Integer.parseInt(part.substring(3));
                    return v < 0 ? 0 : v;
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /** The version both sides speak: the lower of the two, 0 (no server screens) when either side has none. */
    static int negotiate(int ours, int theirs) {
        return Math.max(0, Math.min(ours, theirs));
    }

    // ---- encode ----

    static byte[] encode(ServerMessage m) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            int kind = m instanceof Open ? 1 : m instanceof Update ? 2 : m instanceof Replace ? 3 : 4;
            header(out, kind, m.session(), m.seq());
            switch (m) {
                case Open o -> {
                    writeString(out, o.screenKey(), UiWireLimits.MAX_STRING);
                    writeNode(out, o.root());
                }
                case Update u -> {
                    count(u.changes().size(), UiWireLimits.MAX_UPDATES, "updates");
                    out.writeShort(u.changes().size());
                    for (Change c : u.changes()) {
                        writeString(out, c.widgetId(), 64);
                        out.writeByte(c.prop().ordinal() + 1);
                        writeChange(out, c);
                    }
                }
                case Replace r -> writeNode(out, r.root());
                case Close c -> { }
            }
        } catch (IOException e) {
            throw new WireException("cannot encode: " + e);
        }
        byte[] data = bytes.toByteArray();
        if (data.length > UiWireLimits.MAX_TO_CLIENT) {
            throw new WireException("message is " + data.length + " bytes, over the limit of " + UiWireLimits.MAX_TO_CLIENT);
        }
        if (!decodeServer(data).equals(m)) { // the sender never emits what the receiver would refuse or read differently
            throw new WireException("message does not survive a round trip (a value out of its field's range)");
        }
        return data;
    }

    static byte[] encode(Event e) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            header(out, e.kind().ordinal() + 1, e.session(), e.seq());
            writeString(out, e.widgetId(), 64);
            writeValue(out, e.value());
            if (e.kind() == EventKind.SUBMIT) {
                count(e.fields().size(), UiWireLimits.MAX_FIELDS, "fields");
                out.writeShort(e.fields().size());
                for (Map.Entry<String, String> f : e.fields().entrySet()) {
                    writeString(out, f.getKey(), 64);
                    writeString(out, f.getValue(), UiWireLimits.MAX_FIELD_VALUE);
                }
            }
        } catch (IOException ex) {
            throw new WireException("cannot encode: " + ex);
        }
        byte[] data = bytes.toByteArray();
        if (data.length > UiWireLimits.MAX_TO_SERVER) {
            throw new WireException("event is " + data.length + " bytes, over the limit of " + UiWireLimits.MAX_TO_SERVER);
        }
        if (!decodeEvent(data).equals(e)) {
            throw new WireException("event does not survive a round trip (a value out of its field's range)");
        }
        return data;
    }

    private static void header(DataOutputStream out, int kind, long session, long seq) throws IOException {
        out.writeByte(UiWireLimits.VERSION);
        out.writeByte(kind);
        u32(out, session, "session");
        u32(out, seq, "seq");
    }

    private static void u32(DataOutputStream out, long v, String what) throws IOException {
        if (v < 0 || v > 0xFFFFFFFFL) {
            throw new WireException(what + " out of range: " + v);
        }
        out.writeInt((int) v);
    }

    private static void count(int n, int max, String what) {
        if (n > max) {
            throw new WireException("too many " + what + ": " + n + " (limit " + max + ")");
        }
    }

    private static void writeString(DataOutputStream out, String s, int maxChars) throws IOException {
        if (s == null) {
            throw new WireException("null string");
        }
        if (s.length() > maxChars) {
            throw new WireException("string of " + s.length() + " characters is over the limit of " + maxChars);
        }
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        out.writeShort(b.length); // <= 3 * 4096, fits
        out.write(b);
    }

    private static void writeValue(DataOutputStream out, Object v) throws IOException {
        switch (v) {
            case null -> out.writeByte(0);
            case String s -> { out.writeByte(1); writeString(out, s, UiWireLimits.MAX_FIELD_VALUE); }
            case Double d -> { out.writeByte(2); out.writeDouble(d); }
            case Boolean b -> { out.writeByte(3); out.writeBoolean(b); }
            case Integer i -> { out.writeByte(4); out.writeInt(i); }
            default -> throw new WireException("unsupported value type " + v.getClass().getSimpleName());
        }
    }

    private static void writeChange(DataOutputStream out, Change c) throws IOException {
        Object v = c.value();
        switch (c.prop()) {
            case TEXT -> writeString(out, (String) v, UiWireLimits.MAX_STRING);
            case VALUE -> out.writeDouble((Double) v);
            case ENABLED, VISIBLE -> out.writeBoolean((Boolean) v);
            case SELECTED -> out.writeInt((Integer) v);
            case ITEMS -> {
                @SuppressWarnings("unchecked") List<String> items = (List<String>) v;
                count(items.size(), UiWireLimits.MAX_OPTIONS, "options");
                out.writeShort(items.size());
                for (String s : items) {
                    writeString(out, s, UiWireLimits.MAX_STRING);
                }
            }
        }
    }

    private static void writeNode(DataOutputStream out, Node n) throws IOException {
        out.writeByte(n.kind().ordinal() + 1);
        int flags = (n.width() > 0 ? 1 : 0) | (n.height() > 0 ? 2 : 0) | (n.grow() > 0 ? 4 : 0)
                | (n.padding() > 0 ? 8 : 0) | (!n.tooltip().isEmpty() ? 16 : 0) | (!n.enabledIf().isEmpty() ? 32 : 0)
                | (!n.visibleIf().isEmpty() ? 64 : 0);
        out.writeByte(flags);
        if ((flags & 1) != 0) out.writeShort(n.width());
        if ((flags & 2) != 0) out.writeShort(n.height());
        if ((flags & 4) != 0) out.writeByte(n.grow());
        if ((flags & 8) != 0) out.writeByte(n.padding());
        if ((flags & 16) != 0) writeString(out, n.tooltip(), UiWireLimits.MAX_STRING);
        if ((flags & 32) != 0) writeString(out, n.enabledIf(), 64);
        if ((flags & 64) != 0) writeString(out, n.visibleIf(), 64);
        switch (n.kind()) {
            case COLUMN, ROW, SCROLL, FRAME, TABS, ABSOLUTE -> { }
            case GRID -> out.writeByte(n.columns());
            case TAB -> { writeString(out, n.id(), 64); writeString(out, n.text(), UiWireLimits.MAX_STRING); }
            case PLACED -> { out.writeShort(n.x()); out.writeShort(n.y()); }
            case LABEL -> writeString(out, n.text(), UiWireLimits.MAX_STRING);
            case BUTTON -> { writeString(out, n.id(), 64); writeString(out, n.text(), UiWireLimits.MAX_STRING); }
            case TEXT_FIELD -> {
                writeString(out, n.id(), 64);
                writeString(out, n.hint(), UiWireLimits.MAX_STRING);
                writeString(out, n.text(), UiWireLimits.MAX_FIELD_VALUE);
            }
            case SLIDER -> {
                writeString(out, n.id(), 64);
                writeString(out, n.text(), UiWireLimits.MAX_STRING);
                out.writeDouble(n.min());
                out.writeDouble(n.max());
                out.writeDouble(n.step());
                out.writeDouble(n.value());
            }
            case TOGGLE -> {
                writeString(out, n.id(), 64);
                writeString(out, n.text(), UiWireLimits.MAX_STRING);
                out.writeBoolean(n.flag());
            }
            case CYCLE, LIST -> {
                writeString(out, n.id(), 64);
                writeString(out, n.text(), UiWireLimits.MAX_STRING);
                count(n.options().size(), UiWireLimits.MAX_OPTIONS, "options");
                out.writeShort(n.options().size());
                for (String o : n.options()) {
                    writeString(out, o, UiWireLimits.MAX_STRING);
                }
                out.writeShort(n.selected());
            }
            case ITEM_ICON -> { writeString(out, n.text(), 256); out.writeByte(n.count()); }
            case IMAGE -> writeString(out, n.text(), 256);
            case SPACER -> { }
        }
        if (hasChildren(n.kind())) {
            count(n.children().size(), UiWireLimits.MAX_NODES, "children");
            out.writeShort(n.children().size());
            for (Node c : n.children()) {
                writeNode(out, c);
            }
        }
    }

    private static boolean hasChildren(Kind k) {
        return switch (k) {
            case COLUMN, ROW, GRID, SCROLL, TABS, TAB, ABSOLUTE, PLACED, FRAME -> true;
            default -> false;
        };
    }

    // ---- decode ----

    static ServerMessage decodeServer(byte[] data) {
        if (data.length > UiWireLimits.MAX_TO_CLIENT) {
            throw new WireException("message is " + data.length + " bytes, over the limit of " + UiWireLimits.MAX_TO_CLIENT);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int version = in.readUnsignedByte();
            if (version != UiWireLimits.VERSION) {
                throw new WireException("unknown wire version " + version + " (this build speaks " + UiWireLimits.VERSION + ")");
            }
            int kind = in.readUnsignedByte();
            long session = in.readInt() & 0xFFFFFFFFL;
            long seq = in.readInt() & 0xFFFFFFFFL;
            ServerMessage m = switch (kind) {
                case 1 -> new Open(session, seq, readString(in, UiWireLimits.MAX_STRING), readTree(in));
                case 2 -> new Update(session, seq, readChanges(in));
                case 3 -> new Replace(session, seq, readTree(in));
                case 4 -> new Close(session, seq);
                default -> throw new WireException("unknown message kind " + kind);
            };
            end(in);
            return m;
        } catch (EOFException e) {
            throw new WireException("truncated message");
        } catch (IOException e) {
            throw new WireException("unreadable message: " + e);
        }
    }

    static Event decodeEvent(byte[] data) {
        if (data.length > UiWireLimits.MAX_TO_SERVER) {
            throw new WireException("event is " + data.length + " bytes, over the limit of " + UiWireLimits.MAX_TO_SERVER);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int version = in.readUnsignedByte();
            if (version != UiWireLimits.VERSION) {
                throw new WireException("unknown wire version " + version + " (this build speaks " + UiWireLimits.VERSION + ")");
            }
            int kind = in.readUnsignedByte();
            if (kind < 1 || kind > EventKind.values().length) {
                throw new WireException("unknown event kind " + kind);
            }
            long session = in.readInt() & 0xFFFFFFFFL;
            long seq = in.readInt() & 0xFFFFFFFFL;
            EventKind ek = EventKind.values()[kind - 1];
            String id = readId(in, "widget id");
            Object value = readValue(in);
            Map<String, String> fields = new LinkedHashMap<>();
            if (ek == EventKind.SUBMIT) {
                int n = in.readUnsignedShort();
                count(n, UiWireLimits.MAX_FIELDS, "fields");
                for (int i = 0; i < n; i++) {
                    String key = readId(in, "field id");
                    if (fields.put(key, readString(in, UiWireLimits.MAX_FIELD_VALUE)) != null) {
                        throw new WireException("duplicate field id " + key);
                    }
                }
            }
            end(in);
            return new Event(session, seq, ek, id, value, fields);
        } catch (EOFException e) {
            throw new WireException("truncated event");
        } catch (IOException e) {
            throw new WireException("unreadable event: " + e);
        }
    }

    private static void end(DataInputStream in) throws IOException {
        if (in.available() > 0) {
            throw new WireException(in.available() + " unexpected trailing bytes");
        }
    }

    private static String readString(DataInputStream in, int maxChars) throws IOException {
        int length = in.readUnsignedShort();
        if (length > maxChars * 3 || length > in.available()) {
            throw new WireException("string of " + length + " bytes is over the limit or truncated (limit " + maxChars + " characters)");
        }
        byte[] b = new byte[length];
        in.readFully(b);
        String s;
        try {
            s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            throw new WireException("string is not valid UTF-8");
        }
        if (s.length() > maxChars) {
            throw new WireException("string of " + s.length() + " characters is over the limit of " + maxChars);
        }
        return s;
    }

    private static String readId(DataInputStream in, String what) throws IOException {
        String s = readString(in, 64);
        if (!UiWireLimits.ID.matcher(s).matches()) {
            throw new WireException("bad " + what + " '" + printable(s) + "'");
        }
        return s;
    }

    private static String printable(String s) {
        String t = s.length() > 40 ? s.substring(0, 40) + "..." : s;
        return t.replaceAll("\\p{Cntrl}", "?");
    }

    private static Object readValue(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        return switch (type) {
            case 0 -> null;
            case 1 -> readString(in, UiWireLimits.MAX_FIELD_VALUE);
            case 2 -> finite(in.readDouble(), "value");
            case 3 -> in.readBoolean();
            case 4 -> in.readInt();
            default -> throw new WireException("unknown value type " + type);
        };
    }

    private static double finite(double d, String what) {
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            throw new WireException(what + " is not a finite number");
        }
        return d;
    }

    private static List<Change> readChanges(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        count(n, UiWireLimits.MAX_UPDATES, "updates");
        List<Change> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = readId(in, "widget id");
            int p = in.readUnsignedByte();
            if (p < 1 || p > Prop.values().length) {
                throw new WireException("unknown update property " + p);
            }
            Prop prop = Prop.values()[p - 1];
            Object v = switch (prop) {
                case TEXT -> readString(in, UiWireLimits.MAX_STRING);
                case VALUE -> finite(in.readDouble(), "value");
                case ENABLED, VISIBLE -> in.readBoolean();
                case SELECTED -> in.readInt();
                case ITEMS -> readStrings(in);
            };
            out.add(new Change(id, prop, v));
        }
        return out;
    }

    private static List<String> readStrings(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        count(n, UiWireLimits.MAX_OPTIONS, "options");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(readString(in, UiWireLimits.MAX_STRING));
        }
        return out;
    }

    /** Reads a whole tree with its tree-wide rules (node count, unique ids). */
    private static Node readTree(DataInputStream in) throws IOException {
        return readNode(in, 1, new int[1], new HashSet<>());
    }

    private static Node readNode(DataInputStream in, int depth, int[] nodes, Set<String> ids) throws IOException {
        if (depth > UiWireLimits.MAX_DEPTH) {
            throw new WireException("tree is deeper than " + UiWireLimits.MAX_DEPTH);
        }
        if (++nodes[0] > UiWireLimits.MAX_NODES) {
            throw new WireException("tree has more than " + UiWireLimits.MAX_NODES + " nodes");
        }
        int type = in.readUnsignedByte();
        if (type < 1 || type > Kind.values().length) {
            throw new WireException("unknown node type " + type);
        }
        Kind kind = Kind.values()[type - 1];
        int flags = in.readUnsignedByte();
        if ((flags & 128) != 0) {
            throw new WireException("reserved modifier bit set");
        }
        Builder b = Node.of(kind).edit();
        int width = 0, height = 0;
        if ((flags & 1) != 0) width = pixels(in.readUnsignedShort(), "width");
        if ((flags & 2) != 0) height = pixels(in.readUnsignedShort(), "height");
        b.size(width, height);
        if ((flags & 4) != 0) b.grow(in.readUnsignedByte());
        if ((flags & 8) != 0) b.padding(in.readUnsignedByte());
        if ((flags & 16) != 0) b.tooltip(readString(in, UiWireLimits.MAX_STRING));
        if ((flags & 32) != 0) b.enabledIf(readId(in, "enabledIf key"));
        if ((flags & 64) != 0) b.visibleIf(readId(in, "visibleIf key"));
        switch (kind) {
            case COLUMN, ROW, SCROLL, FRAME, TABS, ABSOLUTE, SPACER -> { }
            case GRID -> {
                int c = in.readUnsignedByte();
                if (c < 1 || c > UiWireLimits.MAX_GRID_COLUMNS) {
                    throw new WireException("grid columns " + c + " not in 1.." + UiWireLimits.MAX_GRID_COLUMNS);
                }
                b.columns(c);
            }
            case TAB -> b.id(unique(readId(in, "tab id"), ids)).text(readString(in, UiWireLimits.MAX_STRING));
            case PLACED -> b.at(pixelsSigned(in.readShort(), "x"), pixelsSigned(in.readShort(), "y"));
            case LABEL -> b.text(readString(in, UiWireLimits.MAX_STRING));
            case BUTTON -> b.id(unique(readId(in, "widget id"), ids)).text(readString(in, UiWireLimits.MAX_STRING));
            case TEXT_FIELD -> b.id(unique(readId(in, "widget id"), ids)).hint(readString(in, UiWireLimits.MAX_STRING))
                    .text(readString(in, UiWireLimits.MAX_FIELD_VALUE));
            case SLIDER -> {
                b.id(unique(readId(in, "widget id"), ids)).text(readString(in, UiWireLimits.MAX_STRING));
                double lo = finite(in.readDouble(), "min"), hi = finite(in.readDouble(), "max");
                double st = finite(in.readDouble(), "step"), v = finite(in.readDouble(), "value");
                if (lo >= hi || st < 0 || v < lo || v > hi) {
                    throw new WireException("slider range is inconsistent (min " + lo + ", max " + hi + ", step " + st + ", value " + v + ")");
                }
                b.range(lo, hi, st, v);
            }
            case TOGGLE -> b.id(unique(readId(in, "widget id"), ids)).text(readString(in, UiWireLimits.MAX_STRING))
                    .flag(in.readBoolean());
            case CYCLE, LIST -> {
                b.id(unique(readId(in, "widget id"), ids)).text(readString(in, UiWireLimits.MAX_STRING));
                List<String> opts = readStrings(in);
                int sel = in.readShort();
                if (kind == Kind.CYCLE && opts.isEmpty()) {
                    throw new WireException("a cycle needs at least one option");
                }
                if (sel < (kind == Kind.LIST ? -1 : 0) || sel >= opts.size()) {
                    throw new WireException("selected index " + sel + " is outside the " + opts.size() + " options");
                }
                b.options(opts, sel);
            }
            case ITEM_ICON -> {
                b.text(resource(in));
                int c = in.readUnsignedByte();
                if (c < 1 || c > 99) {
                    throw new WireException("item count " + c + " not in 1..99");
                }
                b.count(c);
            }
            case IMAGE -> {
                String path = resource(in);
                if (path.contains("..") || path.contains("//")) {
                    throw new WireException("bad image path '" + printable(path) + "'");
                }
                if (width < 1 || height < 1) {
                    throw new WireException("an image needs a width and a height");
                }
                b.text(path);
            }
        }
        if (hasChildren(kind)) {
            int n = in.readUnsignedShort();
            if (n > UiWireLimits.MAX_NODES - nodes[0] + 0) {
                throw new WireException("tree has more than " + UiWireLimits.MAX_NODES + " nodes");
            }
            boolean single = kind == Kind.SCROLL || kind == Kind.FRAME || kind == Kind.TAB || kind == Kind.PLACED;
            if (single && n != 1) {
                throw new WireException(kind + " needs exactly one child, has " + n);
            }
            List<Node> kids = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Node c = readNode(in, depth + 1, nodes, ids);
                if (kind == Kind.TABS && c.kind() != Kind.TAB || kind == Kind.ABSOLUTE && c.kind() != Kind.PLACED
                        || kind != Kind.TABS && c.kind() == Kind.TAB || kind != Kind.ABSOLUTE && c.kind() == Kind.PLACED) {
                    throw new WireException(c.kind() + " is not allowed inside " + kind);
                }
                kids.add(c);
            }
            b.children(kids);
        }
        return b.build();
    }

    private static String resource(DataInputStream in) throws IOException {
        String s = readString(in, 256);
        if (!UiWireLimits.RESOURCE.matcher(s).matches()) {
            throw new WireException("bad resource name '" + printable(s) + "'");
        }
        return s;
    }

    private static String unique(String id, Set<String> ids) {
        if (!ids.add(id)) {
            throw new WireException("duplicate widget id " + id);
        }
        return id;
    }

    private static int pixels(int v, String what) {
        if (v > UiWireLimits.MAX_PIXELS) {
            throw new WireException(what + " " + v + " is over " + UiWireLimits.MAX_PIXELS);
        }
        return v;
    }

    private static int pixelsSigned(short v, String what) {
        if (v < -UiWireLimits.MAX_PIXELS || v > UiWireLimits.MAX_PIXELS) {
            throw new WireException(what + " " + v + " is outside +-" + UiWireLimits.MAX_PIXELS);
        }
        return v;
    }
}
