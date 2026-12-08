package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Side;
import dev.danielstephenson.mclathe.bridge.LatheBridge;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Runs without the game and without bytecode injection: loads the real example mod jars (server and
 * client) from a mods folder through the real loader, then fires bridge events the way injected game
 * code would, with stand-ins that have the same public method and field names as the 26.3 classes.
 * Proves discovery, config, the bridge, dispatch, facades, commands and both mods.
 * Usage: DispatchSmokeTest &lt;dir with mods/ and config/&gt;
 */
public final class DispatchSmokeTest {

    /** ServerPlayer stand-in: public getPlainTextName(). */
    public static final class FakePlayer {
        public String getPlainTextName() { return "Steve"; }
    }

    /** BlockPos stand-in: public getX/getY/getZ (declared on Vec3i in the game). */
    public static final class FakeBlockPos {
        private final int y;
        public FakeBlockPos() { this(-61); }
        public FakeBlockPos(int y) { this.y = y; }
        public int getX() { return 3; }
        public int getY() { return y; }
        public int getZ() { return -7; }
    }

    /** BlockHitResult stand-in: public getBlockPos(). */
    public static final class FakeHit {
        public FakeBlockPos getBlockPos() { return new FakeBlockPos(); }
    }

    /** ServerPlayerGameMode stand-in: protected final field player. */
    public static final class FakeGameMode {
        protected final FakePlayer player = new FakePlayer();
    }

    /** ServerGamePacketListenerImpl stand-in: public field player. */
    public static final class FakeListener {
        public FakePlayer player = new FakePlayer();
    }

    /** PlayerChatMessage stand-in: public signedContent(). */
    public static final class FakeChat {
        private final String text;
        public FakeChat() { this("hi all"); }
        public FakeChat(String text) { this.text = text; }
        public String signedContent() { return text; }
    }

    /** Font stand-in: public final int lineHeight. */
    public static final class FakeFont {
        public final int lineHeight = 9;
    }

    /** Hud stand-in: public getFont(). */
    public static final class FakeHud {
        public FakeFont getFont() { return new FakeFont(); }
    }

    /** GuiGraphicsExtractor stand-in: text(Font, String, x, y, color, shadow), guiWidth(), guiHeight(). */
    public static final class FakeExtractor {
        public final StringBuilder drawn = new StringBuilder();
        public void text(FakeFont font, String text, int x, int y, int color, boolean shadow) {
            drawn.append(String.format("%s@%d,%d #%08X shadow=%s;", text, x, y, color, shadow));
        }
        public int guiWidth() { return 427; }
        public int guiHeight() { return 240; }
    }

    /** CommandSourceStack stand-in: getTextName() (no Component class, so replies print a fallback line). */
    public static final class FakeSource {
        public String getTextName() { return "Steve"; }
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path clientConfig = root.resolve("config/hello-lathe-client.properties");
        Files.deleteIfExists(clientConfig);
        PrintStream realOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true));
        List<String> mods;
        FakeExtractor hudFrame = null;
        CommandRegistry commands = new CommandRegistry();
        try {
            EventBus bus = new EventBus(commands);
            mods = new ModLoader(root.resolve("mods"), Side.SERVER, bus, commands).loadAll();
            LatheAgent.registerBuiltins(commands, mods);
            LatheBridge.install(bus);
            Object server = new Object();
            LatheBridge.fireIfTrue(false, HookPoint.SERVER_STARTED, server); // must not fire
            LatheBridge.fireIfTrue(true, HookPoint.SERVER_STARTED, server);
            for (int i = 0; i < 600; i++) {
                LatheBridge.fire(HookPoint.SERVER_TICK, server);
            }
            LatheBridge.fire(HookPoint.PLAYER_JOINED, new FakePlayer());
            LatheBridge.fire(HookPoint.BLOCK_USE, new FakePlayer(), new FakeHit());
            LatheBridge.fireIfTrue(false, HookPoint.BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos()); // must not fire
            LatheBridge.fireIfTrue(true, HookPoint.BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos());
            LatheBridge.fire(HookPoint.CHAT_MESSAGE, new FakeListener(), new FakeChat());
            // Cancellable events (the smoke config protects y <= -62 and blocks the word "forbidden")
            check(!LatheBridge.cancel(HookPoint.BEFORE_BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos(-61)), "break allowed");
            check(LatheBridge.cancel(HookPoint.BEFORE_BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos(-62)), "break cancelled");
            check(!LatheBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("hi all")), "chat allowed");
            check(LatheBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("a Forbidden word")), "chat cancelled");
            LatheBridge.install((event, a, b) -> { throw new IllegalStateException("broken sink"); });
            check(!LatheBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("forbidden")), "fail-safe: no cancel on error");
            LatheBridge.install(bus);
            // Commands, with arguments already resolved the way the Brigadier proxy resolves them
            check(commands.execute("lathe", new FakeSource(), Map.of()) == 1, "/lathe ran");
            check(commands.execute("hello", new FakeSource(), Map.of()) == 1, "/hello ran");
            check(commands.execute("hello", new FakeSource(), Map.of("name", "Alex")) == 1, "/hello Alex ran");
            check(commands.execute("poke", new FakeSource(), Map.of("target", new FakePlayer(), "times", 3)) == 1, "/poke ran");
            LatheBridge.fire(HookPoint.SERVER_STOPPING, server);

            Object client = new Object();
            hudFrame = new FakeExtractor();
            LatheBridge.fire(HookPoint.CLIENT_STARTED, client);
            LatheBridge.fire(HookPoint.TITLE_SCREEN, client);
            for (int i = 0; i < 200; i++) {
                LatheBridge.fire(HookPoint.CLIENT_TICK, client);
            }
            LatheBridge.fire(HookPoint.HUD_TEXT, new FakeHud(), hudFrame);
            LatheBridge.fire(HookPoint.HUD_TEXT, new FakeHud(), hudFrame);
            LatheBridge.fire(HookPoint.CLIENT_STOPPING, client);
        } finally {
            System.setOut(realOut);
        }
        String out = captured.toString();
        System.out.print(out);
        check(mods.equals(List.of("hello-lathe-client", "hello-lathe")), "both example mods loaded: " + mods);
        check(out.contains("greeting=\"Hi there\""), "config file value read");
        check(count(out, "server started; hello from mc-lathe") == 1, "server_started fired once");
        check(out.contains("[mc-lathe/hello-lathe] tick 600"), "tick listener saw tick 600");
        check(out.contains("[mc-lathe/hello-lathe] Hi there, Steve"), "player join with configured greeting");
        check(out.contains("Steve used block at 3, -61, -7"), "block use");
        check(count(out, "Steve broke block at 3, -61, -7") == 1, "block break fired once, only when true");
        check(out.contains("chat from Steve: hi all"), "chat");
        check(out.contains("(reply to Steve) mc-lathe: 2 mod(s) loaded: hello-lathe-client, hello-lathe"), "/lathe reply");
        check(out.contains("/hello run by Steve"), "/hello handler");
        check(out.contains("server stopping after 600 ticks"), "stopping event");
        check(count(out, "kept block at 3, -62, -7 (protected") == 1, "before_block_break listener cancelled once");
        check(count(out, "dropped chat from Steve") == 1, "before_chat listener cancelled once (the broken sink saw the other)");
        check(out.contains("(reply to Steve) Hi there, Steve (mods:"), "/hello reply");
        check(out.contains("(reply to Steve) Hi there, Alex (mods:"), "/hello <name> reply");
        check(out.contains("(reply to Steve) poked Steve 3 time(s)"), "/poke <player> <times> reply");
        check(hudFrame.drawn.toString().equals(
                "mc-lathe: 2 mod(s) loaded@4,4 #FFFFFFFF shadow=true;mc-lathe: 2 mod(s) loaded@4,4 #FFFFFFFF shadow=true;"),
                "HUD text drawn opaque with shadow: " + hudFrame.drawn);
        check(count(out, "HUD text drawn (427x240 GUI pixels)") == 1, "HUD listener logged once");
        check(out.contains("[mc-lathe/hello-lathe-client] client started; hello from mc-lathe"), "client started");
        check(out.contains("[mc-lathe/hello-lathe-client] title screen shown"), "title screen");
        check(out.contains("[mc-lathe/hello-lathe-client] client tick 200"), "client tick");
        check(out.contains("client stopping after 200 ticks"), "client stopping");
        check(Files.readString(clientConfig).contains("report-every-ticks=200"), "default config written");
        System.out.println("DispatchSmokeTest: PASS");
    }

    private static int count(String s, String needle) {
        return s.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
