package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.DialogAnswer;
import dev.danielstephenson.arbor.api.DialogHandle;
import dev.danielstephenson.arbor.api.DialogSpec;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Text;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Forms for unmodified clients through the game's own dialog screen. 26.3 names (javap -p on the server jar):
 * {@code ClientboundShowDialogPacket(Holder<Dialog>)} with {@code Holder.direct(T)} (no registry entry),
 * {@code ClientboundClearDialogPacket.INSTANCE}, {@code MultiActionDialog(CommonDialogData, List<ActionButton>,
 * Optional<ActionButton>, int columns)}, {@code CommonDialogData(Component title, Optional<Component> externalTitle,
 * boolean canCloseWithEscape, boolean pause, DialogAction, List<DialogBody>, List<Input>)}, {@code body.PlainMessage(Component, int)},
 * {@code Input(String key, InputControl)}, {@code input.TextInput(int, Component, boolean, String, int, Optional<MultilineOptions>)},
 * {@code BooleanInput(Component, boolean, String onTrue, String onFalse)}, {@code NumberRangeInput(int, Component, String labelFormat,
 * RangeInfo(float, float, Optional<Float>, Optional<Float>))}, {@code SingleOptionInput(int, List<Entry(String, Optional<Component>, boolean)>,
 * Component, boolean)}, {@code ActionButton(CommonButtonData(Component, int), Optional<Action>)}, {@code action.CustomAll(Identifier,
 * Optional<CompoundTag>)}, {@code DialogAction.CLOSE}, {@code Dialog.DIRECT_CODEC} (encoded to NBT first, so a spec the game cannot
 * encode fails here and never reaches the connection), and the answer {@code ServerboundCustomClickActionPacket(Identifier, Optional<Tag>)}
 * handled by {@code ServerCommonPacketListenerImpl.handleCustomClickAction} (hook {@code custom_click}; it runs on the network
 * thread, the callback is moved to the server thread with {@code MinecraftServer.execute}).
 *
 * <p>Answers are untrusted. Each dialog has a random id {@code arbor:dialog/<token>/<button number>}; an answer is accepted only
 * when the token exists, was issued to the sending player, has not expired and was not answered yet (the session is removed
 * atomically), the payload is a small compound whose values match the spec's inputs, and the button number is one of the
 * spec's. Anything else is dropped with a throttled log line. Nothing here is saved to the world.
 */
final class GameDialogs {
    static final String PREFIX = "arbor:dialog/";
    static final int MAX_OPEN_PER_PLAYER = 8;
    static final long TTL_NANOS = 10L * 60 * 1_000_000_000L;
    private static final int MAX_PAYLOAD_KEYS = 64;
    private static final String DIALOG = "net.minecraft.server.dialog.";
    private static final String CHAT = "net.minecraft.network.chat.";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong LAST_LOG = new AtomicLong();
    private static volatile long dropped;

    private GameDialogs() {}

    private static final class Session implements DialogHandle {
        final String token;
        final UUID owner;
        final Object playerHandle;
        final DialogSpec spec;
        final Consumer<DialogAnswer> callback;
        final long expires;

        Session(String token, Object playerHandle, DialogSpec spec, Consumer<DialogAnswer> callback) {
            this.token = token;
            this.owner = GameAccess.uuid(playerHandle);
            this.playerHandle = playerHandle;
            this.spec = spec;
            this.callback = callback;
            this.expires = System.nanoTime() + TTL_NANOS;
        }

        @Override public boolean isOpen() {
            return SESSIONS.get(token) == this && System.nanoTime() - expires < 0;
        }

        @Override public void close() {
            if (SESSIONS.remove(token, this)) {
                GameAccess.unchecked("clear dialog", () -> {
                    Class<?> c = Reflect.gameClass(playerHandle, "net.minecraft.network.protocol.common.ClientboundClearDialogPacket");
                    send(playerHandle, c.getField("INSTANCE").get(null));
                    return null;
                });
            }
        }
    }

    /** {@code ServerPlayer.connection.send(Packet)}. */
    private static void send(Object player, Object packet) throws ReflectiveOperationException {
        Reflect.call(player.getClass().getField("connection").get(player), "send", packet);
    }

    static long dropped() {
        return dropped;
    }

    static int open() {
        return SESSIONS.size();
    }

    static DialogHandle show(Object playerHandle, DialogSpec spec, Consumer<DialogAnswer> callback) {
        if (spec == null || callback == null) {
            throw new IllegalArgumentException("showDialog needs a spec and a callback");
        }
        purge(playerHandle);
        String token = Long.toHexString(RANDOM.nextLong() & Long.MAX_VALUE) + Long.toHexString(RANDOM.nextLong() & Long.MAX_VALUE);
        Session session = new Session(token, playerHandle, spec, callback);
        Object packet = GameAccess.unchecked("dialog packet", () -> packet(playerHandle, spec, token));
        SESSIONS.put(token, session);
        GameAccess.unchecked("send dialog", () -> {
            send(playerHandle, packet);
            return null;
        });
        return session;
    }

    /** Drops expired dialogs, and the oldest of this player's when there are too many. */
    private static void purge(Object playerHandle) {
        long now = System.nanoTime();
        SESSIONS.values().removeIf(s -> now - s.expires >= 0);
        UUID uuid = GameAccess.uuid(playerHandle);
        List<Session> mine = new ArrayList<>();
        SESSIONS.values().forEach(s -> {
            if (s.owner.equals(uuid)) {
                mine.add(s);
            }
        });
        mine.sort((a, b) -> Long.compare(a.expires, b.expires));
        while (mine.size() >= MAX_OPEN_PER_PLAYER) {
            SESSIONS.remove(mine.remove(0).token);
        }
    }

    static void playerLeft(UUID uuid) {
        SESSIONS.values().removeIf(s -> s.owner.equals(uuid));
    }

    // ---- building the packet ----

    private static Object comp(Object g, String text) {
        return GameText.component(g, Text.literal(text));
    }

    private static Object packet(Object g, DialogSpec spec, String token) throws ReflectiveOperationException {
        List<Object> body = new ArrayList<>();
        Class<?> plain = Reflect.gameClass(g, DIALOG + "body.PlainMessage");
        for (String line : spec.body()) {
            body.add(Reflect.create(plain, comp(g, line), 300));
        }
        List<Object> inputs = new ArrayList<>();
        Class<?> input = Reflect.gameClass(g, DIALOG + "Input");
        for (DialogSpec.Input in : spec.inputs()) {
            inputs.add(Reflect.create(input, in.key(), control(g, in)));
        }
        Class<?> customAll = Reflect.gameClass(g, DIALOG + "action.CustomAll");
        Class<?> buttonData = Reflect.gameClass(g, DIALOG + "CommonButtonData");
        Class<?> actionButton = Reflect.gameClass(g, DIALOG + "ActionButton");
        Class<?> identifier = Reflect.gameClass(g, "net.minecraft.resources.Identifier");
        List<Object> buttons = new ArrayList<>();
        for (int i = 0; i < spec.buttons().size(); i++) {
            Object id = Reflect.call(identifier, "tryParse", PREFIX + token + "/" + i);
            Object action = Reflect.create(customAll, id, Optional.empty());
            Object data = Reflect.create(buttonData, comp(g, spec.buttons().get(i).label()), 150);
            buttons.add(Reflect.create(actionButton, data, Optional.of(action)));
        }
        Class<?> dialogAction = Reflect.gameClass(g, DIALOG + "DialogAction");
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object close = Enum.valueOf((Class<? extends Enum>) dialogAction, "CLOSE");
        Object common = Reflect.create(Reflect.gameClass(g, DIALOG + "CommonDialogData"), comp(g, spec.title()), Optional.empty(),
                spec.canClose(), false, close, body, inputs);
        Object dialog = Reflect.create(Reflect.gameClass(g, DIALOG + "MultiActionDialog"), common, buttons, Optional.empty(),
                Math.min(buttons.size(), 2));
        checkEncodes(g, dialog);
        Object holder = Reflect.call(Reflect.gameClass(g, "net.minecraft.core.Holder"), "direct", dialog);
        return Reflect.create(Reflect.gameClass(g, "net.minecraft.network.protocol.common.ClientboundShowDialogPacket"), holder);
    }

    private static Object control(Object g, DialogSpec.Input in) throws ReflectiveOperationException {
        String pkg = DIALOG + "input.";
        if (in instanceof DialogSpec.TextInput t) {
            Object multiline = Optional.empty();
            if (t.maxLines() > 1) {
                multiline = Optional.of(Reflect.create(Reflect.gameClass(g, pkg + "TextInput$MultilineOptions"),
                        Optional.of(t.maxLines()), Optional.empty()));
            }
            return Reflect.create(Reflect.gameClass(g, pkg + "TextInput"), 300, comp(g, t.label()), true, t.initial(),
                    t.maxLength(), multiline);
        } else if (in instanceof DialogSpec.ToggleInput t) {
            return Reflect.create(Reflect.gameClass(g, pkg + "BooleanInput"), comp(g, t.label()), t.initial(), "true", "false");
        } else if (in instanceof DialogSpec.NumberInput n) {
            Object range = Reflect.create(Reflect.gameClass(g, pkg + "NumberRangeInput$RangeInfo"), (float) n.min(), (float) n.max(),
                    Optional.of((float) n.initial()), n.step() > 0 ? Optional.of((float) n.step()) : Optional.empty());
            return Reflect.create(Reflect.gameClass(g, pkg + "NumberRangeInput"), 300, comp(g, n.label()),
                    "options.generic_value", range);
        }
        DialogSpec.OptionInput o = (DialogSpec.OptionInput) in;
        Class<?> entry = Reflect.gameClass(g, pkg + "SingleOptionInput$Entry");
        List<Object> entries = new ArrayList<>();
        for (DialogSpec.Option opt : o.options()) {
            entries.add(Reflect.create(entry, opt.id(), Optional.of(comp(g, opt.label())), opt.id().equals(o.initial())));
        }
        return Reflect.create(Reflect.gameClass(g, pkg + "SingleOptionInput"), 300, entries, comp(g, o.label()), true);
    }

    /** The game encodes a dialog to NBT on the connection's thread; a failure there would kick the player. Try it first. */
    private static void checkEncodes(Object g, Object dialog) throws ReflectiveOperationException {
        Object codec = Reflect.gameClass(g, DIALOG + "Dialog").getField("DIRECT_CODEC").get(null);
        Object ops = Reflect.gameClass(g, "net.minecraft.nbt.NbtOps").getField("INSTANCE").get(null);
        Object result = Reflect.call(codec, "encodeStart", ops, dialog);
        Optional<?> error = (Optional<?>) Reflect.call(result, "error");
        if (error.isPresent()) {
            throw new IllegalArgumentException("the game cannot encode this dialog: " + Reflect.call(error.get(), "message"));
        }
    }

    // ---- answers ----

    /** The {@code custom_click} hook: true when the click was one of ours (valid or not), so the game's own handler is skipped. */
    static boolean clicked(Object listener, Object packet) {
        String id;
        try {
            id = String.valueOf(Reflect.call(packet, "id"));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        if (!id.startsWith(PREFIX)) {
            return false;
        }
        try {
            answer(listener, packet, id.substring(PREFIX.length()));
        } catch (Throwable t) {
            drop("unexpected " + t);
        }
        return true;
    }

    private static void answer(Object listener, Object packet, String rest) throws ReflectiveOperationException {
        String[] parts = rest.split("/");
        if (parts.length != 2 || parts[0].length() > 40 || parts[1].length() > 3) {
            drop("malformed id");
            return;
        }
        Session s = SESSIONS.get(parts[0]);
        if (s == null || System.nanoTime() - s.expires >= 0) {
            drop("unknown or expired dialog");
            return;
        }
        Object sender;
        try {
            sender = listener.getClass().getField("player").get(listener);
        } catch (ReflectiveOperationException e) {
            drop("click outside play state");
            return;
        }
        if (!s.owner.equals(GameAccess.uuid(sender))) {
            drop("dialog answered by another player");
            return;
        }
        int button;
        try {
            button = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            drop("bad button number");
            return;
        }
        if (button < 0 || button >= s.spec.buttons().size()) {
            drop("button out of range");
            return;
        }
        Optional<?> payload = (Optional<?>) Reflect.call(packet, "payload");
        Map<String, String> values = values(s.spec, payload.orElse(null), sender);
        if (values == null) {
            return;
        }
        if (!SESSIONS.remove(s.token, s)) {
            drop("dialog answered twice");
            return;
        }
        String buttonId = s.spec.buttons().get(button).id();
        Player player = Facades.player(s.playerHandle);
        DialogAnswer answer = new DialogAnswer() {
            @Override public Player player() { return player; }
            @Override public String button() { return buttonId; }
            @Override public Map<String, String> values() { return values; }
        };
        Runnable run = () -> {
            try {
                s.callback.accept(answer);
            } catch (Throwable t) {
                ModLoader.log("dialog: an answer handler failed: " + t);
            }
        };
        Object server = WorldAccess.server;
        if (server == null) {
            drop("no server");
            return;
        }
        Reflect.call(server, "execute", run);
    }

    /** The answer values, checked against the spec; null (and a log line) when anything is wrong. */
    private static Map<String, String> values(DialogSpec spec, Object tag, Object g) throws ReflectiveOperationException {
        Map<String, String> out = new LinkedHashMap<>();
        if (spec.inputs().isEmpty()) {
            return out; // whatever the client attached is ignored
        }
        if (tag == null || !Reflect.gameClass(g, "net.minecraft.nbt.CompoundTag").isInstance(tag)
                || (Integer) Reflect.call(tag, "size") > MAX_PAYLOAD_KEYS) {
            drop("payload is not a small compound");
            return null;
        }
        for (DialogSpec.Input in : spec.inputs()) {
            Object value = Reflect.call(tag, "get", in.key());
            String text = value == null ? null : scalar(value);
            String checked = text == null ? null : check(in, text);
            if (checked == null) {
                drop("bad value for " + in.key());
                return null;
            }
            out.put(in.key(), checked);
        }
        return out;
    }

    /** A string or number tag as text; null for anything else (lists, compounds, arrays). */
    private static String scalar(Object tag) throws ReflectiveOperationException {
        Optional<?> s = (Optional<?>) Reflect.call(tag, "asString");
        if (s.isPresent()) {
            return (String) s.get();
        }
        Optional<?> n = (Optional<?>) Reflect.call(tag, "asNumber");
        return n.isPresent() ? String.valueOf(((Number) n.get()).doubleValue()) : null;
    }

    /** The value in its canonical form, or null when the input does not allow it. */
    static String check(DialogSpec.Input in, String v) {
        if (in instanceof DialogSpec.TextInput t) {
            if (v.length() > t.maxLength()) {
                return null;
            }
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                if (c < 0x20 && !(c == '\n' && t.maxLines() > 1)) {
                    return null;
                }
            }
            return v;
        } else if (in instanceof DialogSpec.ToggleInput) {
            // The game's client sends a toggle as a byte tag (InputControlHandlers$BooleanHandler: ByteTag.valueOf(boolean)),
            // which scalar() reads as "1.0" / "0.0"; the text forms are accepted too.
            return switch (v) {
                case "true", "1.0" -> "true";
                case "false", "0.0" -> "false";
                default -> null;
            };
        } else if (in instanceof DialogSpec.NumberInput n) {
            double d;
            try {
                d = Double.parseDouble(v);
            } catch (NumberFormatException e) {
                return null;
            }
            double slack = (n.max() - n.min()) * 1e-3;
            if (!Double.isFinite(d) || d < n.min() - slack || d > n.max() + slack) {
                return null;
            }
            return Double.toString(Math.max(n.min(), Math.min(n.max(), d)));
        }
        DialogSpec.OptionInput o = (DialogSpec.OptionInput) in;
        return o.options().stream().anyMatch(x -> x.id().equals(v)) ? v : null;
    }

    private static void drop(String why) {
        dropped++;
        long now = System.nanoTime();
        long last = LAST_LOG.get();
        if ((dropped <= 8 || now - last > 5_000_000_000L) && LAST_LOG.compareAndSet(last, now)) {
            ModLoader.log("dialog: dropped an answer (" + why + "); " + dropped + " dropped so far");
        }
    }
}
