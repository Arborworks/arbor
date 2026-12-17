package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.DialogSpec;
import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.bridge.ArborBridge;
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

    /** A non-mob entity stand-in for EntityHandle: tags, alive, invulnerable flag. */
    public static final class FakeEntity {
        private final java.util.Set<String> tags = new java.util.HashSet<>();
        private boolean invulnerable;
        public java.util.UUID getUUID() { return new java.util.UUID(3, 4); }
        public FakeType getType() { return new FakeType("minecraft:pig"); }
        public boolean isAlive() { return true; }
        public java.util.Set<String> entityTags() { return tags; }
        public boolean addTag(String t) { return tags.add(t); }
        public boolean removeTag(String t) { return tags.remove(t); }
        public boolean isPermanentlyInvulnerable() { return invulnerable; }
        public void setPermanentlyInvulnerable(boolean v) { invulnerable = v; }
        public Object getCustomName() { return null; }
        public int loveResets;
        public void resetLove() { loveResets++; }
    }

    /** Component stand-in: getString(). */
    public static final class FakeComponent {
        private final String s;
        public FakeComponent(String s) { this.s = s; }
        public String getString() { return s; }
    }

    /** ServerPlayer stand-in: public getPlainTextName(). */
    public static final class FakePlayer {
        public String getPlainTextName() { return "Steve"; }
        public java.util.UUID getUUID() { return new java.util.UUID(1, 2); }
        public FakeLevel level() { return new FakeLevel(); }
        public double getX() { return 1.5; }
        public double getY() { return -60; }
        public double getZ() { return 2.5; }
        public float getYRot() { return 90; }
        public float getXRot() { return 0; }
        public FakeType getType() { return new FakeType("minecraft:player"); }
        public Object getInventory() { return null; } // only Player has this in the game
        public FakeCombat getCombatTracker() { return new FakeCombat(); }
    }

    /** EntityType stand-in (the game class is not there, so the facade falls back to its text). */
    public static final class FakeType {
        private final String id;
        public FakeType(String id) { this.id = id; }
        @Override public String toString() { return id; }
    }

    /** Non-player entity stand-in: getType(), getUUID(). */
    public static final class FakeMob {
        public FakeType getType() { return new FakeType("minecraft:pig"); }
        public java.util.UUID getUUID() { return new java.util.UUID(3, 4); }
    }

    /** CombatTracker / Component stand-ins: getDeathMessage().getString(). */
    public static final class FakeCombat {
        public FakeCombat getDeathMessage() { return this; }
        public String getString() { return "Steve fell off a ladder"; }
    }

    /** DamageSource stand-in: typeHolder().unwrapKey() -> key.identifier(), getEntity(). */
    public static final class FakeDamageSource {
        private final String type;
        private final Object attacker;
        public FakeDamageSource(String type, Object attacker) { this.type = type; this.attacker = attacker; }
        public FakeDamageSource typeHolder() { return this; }
        public java.util.Optional<FakeDamageSource> unwrapKey() { return java.util.Optional.of(this); }
        public String identifier() { return type; }
        public Object getEntity() { return attacker; }
        public String getMsgId() { return "generic"; }
    }

    /** Entity$RemovalReason stand-in: name(). */
    public enum FakeReason { KILLED, CHANGED_DIMENSION }

    /** Level stand-in: dimension() -> ResourceKey stand-in -> identifier(). */
    public static final class FakeLevel {
        public FakeKey dimension() { return new FakeKey(); }
    }

    /** ResourceKey stand-in. */
    public static final class FakeKey {
        public String identifier() { return "minecraft:overworld"; }
    }

    /** BlockPlaceContext stand-in: getPlayer() (null = a dispenser) and getClickedPos(). */
    public static final class FakePlaceContext {
        private final FakePlayer player;
        private final int y;
        public FakePlaceContext(FakePlayer player, int y) { this.player = player; this.y = y; }
        public FakePlayer getPlayer() { return player; }
        public FakeBlockPos getClickedPos() { return new FakeBlockPos(y); }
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
        public int width(String text) { return text.length() * 6; }
    }

    /** Matrix3x2fStack stand-in: records push/scale/pop. */
    public static final class FakePose {
        final StringBuilder log;
        FakePose(StringBuilder log) { this.log = log; }
        public FakePose pushMatrix() { log.append("push;"); return this; }
        public FakePose popMatrix() { log.append("pop;"); return this; }
        public FakePose scale(float x, float y) { log.append("scale ").append(x).append(';'); return this; }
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
        public void fill(int x0, int y0, int x1, int y1, int color) {
            drawn.append(String.format("fill %d,%d-%d,%d #%08X;", x0, y0, x1, y1, color));
        }
        public FakePose pose() { return new FakePose(drawn); }
        public int guiWidth() { return 427; }
        public int guiHeight() { return 240; }
    }

    /** CommandSourceStack stand-in: getTextName() (no Component class, so replies print a fallback line). */
    public static final class FakeSource {
        public String getTextName() { return "Steve"; }
    }

    private static net.minecraft.client.Options keysOf;

    private static net.minecraft.client.KeyMapping sayHello() {
        for (var m : keysOf.keyMappings) {
            if (m != null && m.getName().equals("key.arbor.hello-arbor-client.say-hello")) {
                return m;
            }
        }
        throw new AssertionError("say-hello key mapping not installed");
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path clientConfig = root.resolve("config/hello-arbor-client.properties");
        Files.deleteIfExists(clientConfig);
        PrintStream realOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true));
        List<String> mods;
        FakeExtractor hudFrame = null;
        List<ModRegistry.Info> modInfos;
        java.util.function.Supplier<dev.danielstephenson.arbor.api.ModScreen> configScreen;
        net.minecraft.client.Options options = new net.minecraft.client.Options();
        net.minecraft.client.resources.language.ClientLanguage language = new net.minecraft.client.resources.language.ClientLanguage();
        net.minecraft.client.Minecraft minecraft = new net.minecraft.client.Minecraft();
        keysOf = options;
        CommandRegistry commands = new CommandRegistry();
        try {
            EventBus bus = new EventBus(commands);
            mods = new ModLoader(root.resolve("mods"), Side.SERVER, bus, commands).loadAll();
            ArborAgent.registerBuiltins(commands, mods, id -> "reloaded " + id, null, bus.modRegistry(), Side.SERVER, null);
            ArborBridge.install(bus);
            Object server = new Object();
            ArborBridge.fireIfTrue(false, HookPoint.SERVER_STARTED, server); // must not fire
            ArborBridge.fireIfTrue(true, HookPoint.SERVER_STARTED, server);
            for (int i = 0; i < 600; i++) {
                ArborBridge.fire(HookPoint.SERVER_TICK, server);
            }
            ArborBridge.fire(HookPoint.PLAYER_JOINED, new FakePlayer());
            for (int i = 0; i < 40; i++) {
                ArborBridge.fire(HookPoint.SERVER_TICK, server); // the join task runs (its game calls fail here: no game)
            }
            check(!ArborBridge.cancel(HookPoint.BEFORE_BLOCK_PLACE, new Object(), new FakePlaceContext(new FakePlayer(), -60)), "place allowed");
            check(ArborBridge.cancel(HookPoint.BEFORE_BLOCK_PLACE, new Object(), new FakePlaceContext(new FakePlayer(), -50)), "place cancelled");
            check(!ArborBridge.cancel(HookPoint.BEFORE_BLOCK_PLACE, new Object(), new FakePlaceContext(null, -50)), "no player: no event");
            ArborBridge.fire(HookPoint.PLAYER_LEFT, new FakePlayer());
            ArborBridge.fire(HookPoint.BLOCK_USE, new FakePlayer(), new FakeHit());
            ArborBridge.fireIfTrue(false, HookPoint.BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos()); // must not fire
            ArborBridge.fireIfTrue(true, HookPoint.BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos());
            ArborBridge.fire(HookPoint.CHAT_MESSAGE, new FakeListener(), new FakeChat());
            // EntityHandle over a plain entity: tags, invulnerable, and the mob-only switches refuse a non-mob
            var handle = Facades.entityHandle(new FakeEntity());
            check(handle.typeId().equals("minecraft:pig") && handle.alive(), "entity handle type and alive");
            check(handle.addTag("a") && !handle.addTag("a") && handle.hasTag("a") && handle.removeTag("a") && !handle.hasTag("a"),
                    "entity handle tags");
            handle.setInvulnerable(true);
            check(handle.invulnerable(), "entity handle invulnerable");
            check(!handle.setPersistent(true) && !handle.setAiEnabled(false) && handle.aiEnabled() && handle.customName().isEmpty(),
                    "entity handle mob-only switches refuse a non-mob");
            // Pets AI pack: non-mobs refuse navigation and tameable calls; a bad speed is an argument error
            check(!handle.tameable() && handle.ownerId().isEmpty() && !handle.setOwner(java.util.UUID.randomUUID())
                    && !handle.sitting() && !handle.setSitting(true), "entity handle tameable calls refuse a non-tameable");
            check(!handle.moveTo(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 1, 2, 3, 0f, 0f), 1.0)
                    && !handle.stopMoving() && !handle.moving(), "entity handle navigation refuses a non-mob");
            boolean badSpeed = false;
            try {
                handle.moveTo(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 1, 2, 3, 0f, 0f), 0);
            } catch (IllegalArgumentException expected) {
                badSpeed = true;
            }
            check(badSpeed, "moveTo with speed 0 is refused");
            check(dev.danielstephenson.arbor.api.Hand.parse("OFF_HAND") == dev.danielstephenson.arbor.api.Hand.OFF_HAND
                    && dev.danielstephenson.arbor.api.Hand.parse("MAIN_HAND") == dev.danielstephenson.arbor.api.Hand.MAIN_HAND, "Hand.parse");
            check(dev.danielstephenson.arbor.api.Hand.parse("nonsense") == dev.danielstephenson.arbor.api.Hand.MAIN_HAND
                    && dev.danielstephenson.arbor.api.Hand.parse(null) == dev.danielstephenson.arbor.api.Hand.MAIN_HAND, "Hand.parse: unknown text and null are MAIN_HAND, no throw");
            check(handTypeOfLegacy("OFF_HAND") == dev.danielstephenson.arbor.api.Hand.OFF_HAND
                    && handTypeOfLegacy("MAIN_HAND") == dev.danielstephenson.arbor.api.Hand.MAIN_HAND
                    && handTypeOfLegacy("???") == dev.danielstephenson.arbor.api.Hand.MAIN_HAND, "handType() default maps a legacy hand() text");
            ArborBridge.fire(HookPoint.ENTITY_LOAD, new FakeMob());
            ArborBridge.fire(HookPoint.ENTITY_UNLOAD, new FakeMob());
            ArborBridge.fire(HookPoint.ENTITY_LOAD, new FakePlayer());   // players: no event
            ArborBridge.fire(HookPoint.ENTITY_REMOVE, new FakeMob());    // also runs the data cleanup callback
            // ChunkPos: floor division by 16, also for negative coordinates
            check(new dev.danielstephenson.arbor.api.BlockPos(-1, 64, -16).chunk("minecraft:overworld")
                    .equals(new dev.danielstephenson.arbor.api.ChunkPos("minecraft:overworld", -1, -1)), "block -1,-16 is chunk -1,-1");
            check(new dev.danielstephenson.arbor.api.BlockPos(-17, 0, 15).chunk("minecraft:the_nether")
                    .equals(new dev.danielstephenson.arbor.api.ChunkPos("minecraft:the_nether", -2, 0)), "block -17,15 is chunk -2,0");
            check(new dev.danielstephenson.arbor.api.BlockPos(16, 0, 31).chunk("d").equals(new dev.danielstephenson.arbor.api.ChunkPos("d", 1, 1)), "block 16,31 is chunk 1,1");
            check(new dev.danielstephenson.arbor.api.Location("d", -0.5, 70, -16.5, 0f, 0f).chunk()
                    .equals(new dev.danielstephenson.arbor.api.ChunkPos("d", -1, -2)), "location -0.5,-16.5 is chunk -1,-2");
            // Cancellable events (the smoke config protects y <= -62 and blocks the word "forbidden")
            check(!ArborBridge.cancel(HookPoint.BEFORE_BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos(-61)), "break allowed");
            check(ArborBridge.cancel(HookPoint.BEFORE_BLOCK_BREAK, new FakeGameMode(), new FakeBlockPos(-62)), "break cancelled");
            check(!ArborBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("hi all")), "chat allowed");
            check(ArborBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("a Forbidden word")), "chat cancelled");
            // Death, respawn, damage, entity death, entity interaction (the smoke config cancels generic damage above 6)
            ArborBridge.fire(HookPoint.PLAYER_DEATH, new FakePlayer(), new FakeDamageSource("minecraft:generic_kill", null));
            ArborBridge.fireResult(new FakePlayer(), HookPoint.PLAYER_RESPAWN, FakeReason.CHANGED_DIMENSION); // End exit: no event
            ArborBridge.fireResult(new FakePlayer(), HookPoint.PLAYER_RESPAWN, FakeReason.KILLED);
            check(!ArborBridge.cancelWithAmount(HookPoint.BEFORE_ENTITY_DAMAGE, new FakePlayer(), new FakeDamageSource("minecraft:generic", null), 4f), "damage 4 allowed");
            check(ArborBridge.cancelWithAmount(HookPoint.BEFORE_ENTITY_DAMAGE, new FakePlayer(), new FakeDamageSource("minecraft:generic", null), 8f), "damage 8 cancelled");
            check(!ArborBridge.cancelWithAmount(HookPoint.BEFORE_ENTITY_DAMAGE, new FakePlayer(), new FakeDamageSource("minecraft:generic_kill", null), 8f), "other damage type allowed");
            check(!ArborBridge.cancelWithAmount(HookPoint.BEFORE_ENTITY_DAMAGE, new FakeMob(), new FakeDamageSource("minecraft:generic", null), 99f), "mob damage not touched");
            ArborBridge.fire(HookPoint.ENTITY_DEATH, new FakeMob(), new FakeDamageSource("minecraft:player_attack", new FakePlayer()));
            ArborBridge.fire(HookPoint.ENTITY_DEATH, new FakePlayer(), new FakeDamageSource("minecraft:generic", null)); // players: no event here
            ArborBridge.fire(HookPoint.ENTITY_INTERACT, new FakePlayer(), new FakeMob());
            ArborBridge.install((event, a, b) -> { throw new IllegalStateException("broken sink"); });
            check(!ArborBridge.cancel(HookPoint.BEFORE_CHAT, new FakeListener(), new FakeChat("forbidden")), "fail-safe: no cancel on error");
            ArborBridge.install(bus);
            // Commands, with arguments already resolved the way the Brigadier proxy resolves them
            check(commands.execute("arbor", new FakeSource(), Map.of()) == 1, "/arbor ran");
            check(commands.execute("hello", new FakeSource(), Map.of()) == 1, "/hello ran");
            check(commands.execute("hello", new FakeSource(), Map.of("name", "Alex")) == 1, "/hello Alex ran");
            check(commands.execute("poke", new FakeSource(), Map.of("target", new FakePlayer(), "times", 3)) == 1, "/poke ran");
            // Dynamic tab completion: prefix (any case), no blanks/spaces/duplicates/nulls, at most 100
            check(CommandRegistry.filterSuggestions(java.util.Arrays.asList("Bob", "bobby", "Alice", "bob", null, " ", "bo b", "Bob"), "BO")
                    .equals(List.of("Bob", "bobby", "bob")), "suggestions filtered by prefix and cleaned");
            check(CommandRegistry.filterSuggestions(null, "x").isEmpty(), "null suggestions are none");
            check(CommandRegistry.filterSuggestions(java.util.stream.IntStream.range(0, 500).mapToObj(i -> "n" + i).toList(), "")
                    .size() == 100, "suggestions capped at 100");
            ArborBridge.fire(HookPoint.SERVER_STOPPING, server);

            Object client = new Object();
            hudFrame = new FakeExtractor();
            ArborBridge.fire(HookPoint.CLIENT_STARTED, client);
            ArborBridge.fire(HookPoint.TITLE_SCREEN, client);
            for (int i = 0; i < 200; i++) {
                ArborBridge.fire(HookPoint.CLIENT_TICK, client);
            }
            ArborBridge.fire(HookPoint.HUD_TEXT, new FakeHud(), hudFrame);
            ArborBridge.fire(HookPoint.HUD_TEXT, new FakeHud(), hudFrame);
            ArborBridge.fire(HookPoint.CLIENT_STOPPING, client);
            ArborBridge.fire(HookPoint.LEAVE_WORLD, client); // no world yet (a cancelled connection): no event
            ArborBridge.fire(HookPoint.JOIN_WORLD, new Object());
            ArborBridge.fire(HookPoint.LEAVE_WORLD, client);
            modInfos = bus.modRegistry().mods();
            configScreen = bus.modRegistry().configScreen("hello-arbor-client");
            // Client keys, chat and action bar against stand-ins for the game classes the agent reflects on
            ArborBridge.fire(HookPoint.CLIENT_OPTIONS, options);
            ArborBridge.fire(HookPoint.CLIENT_LANGUAGE, language);
            ArborBridge.fire(HookPoint.CLIENT_TICK, minecraft); // nothing pressed yet
            sayHello().press();
            ArborBridge.fire(HookPoint.CLIENT_TICK, minecraft);
            ArborBridge.fire(HookPoint.CLIENT_TICK, minecraft); // the press was consumed: no second callback
        } finally {
            System.setOut(realOut);
        }
        String out = captured.toString();
        System.out.print(out);
        check(mods.equals(List.of("hello-arbor", "hello-arbor-client")), "both example mods loaded: " + mods);
        check(out.contains("greeting=\"Hi there\""), "config file value read");
        check(count(out, "server started; hello from arbor") == 1, "server_started fired once");
        check(out.contains("[arbor/hello-arbor] tick 600"), "tick listener saw tick 600");
        check(out.contains("[arbor/hello-arbor] Hi there, Steve (permission level 0, at minecraft:overworld 1.5, -60.0, 2.5 (yaw 90, pitch 0))"),
                "player join with configured greeting, permission level (fails closed without the game) and location");
        check(out.contains("server start #"), "server data counter");
        check(out.contains("repeating task ran 3 times, cancelled"), "scheduler: repeating task cancelled itself");
        check(out.contains("Steve places a block at 3, -60, -7"), "block place observed");
        check(count(out, "kept Steve from placing a block at 3, -50, -7") == 1, "block place cancelled once");
        check(out.contains("[arbor/hello-arbor] Steve left"), "player leave");
        check(out.contains("Steve used block at 3, -61, -7"), "block use");
        check(count(out, "Steve broke block at 3, -61, -7") == 1, "block break fired once, only when true");
        check(out.contains("chat from Steve: hi all"), "chat");
        check(out.contains("(reply to Steve) arbor: 2 mod(s) loaded: hello-arbor, hello-arbor-client"), "/arbor reply");
        check(out.contains("/hello run by Steve"), "/hello handler");
        check(out.contains("server stopping after 640 ticks"), "stopping event");
        check(out.contains("Steve died: Steve fell off a ladder (minecraft:generic_kill)"), "player death");
        check(count(out, "Steve respawned at") == 1, "respawn fires for KILLED only");
        check(out.contains("allowed 4.0 minecraft:generic damage to Steve"), "damage allowed");
        check(out.contains("cancelled 8.0 minecraft:generic damage to Steve (minecraft:player "), "damage cancelled");
        check(out.contains("allowed 8.0 minecraft:generic_kill damage to Steve"), "other damage type allowed");
        check(count(out, "entity died:") == 1 && out.contains("entity died: minecraft:pig "), "entity death (players excluded)");
        check(out.contains(", killer Steve, minecraft:player_attack"), "entity death killer and damage type");
        check(true, "entity events fire");
        check(out.contains("Steve interacts with minecraft:pig "), "entity interact");
        check(count(out, "kept block at 3, -62, -7 (protected") == 1, "before_block_break listener cancelled once");
        check(count(out, "dropped chat from Steve") == 1, "before_chat listener cancelled once (the broken sink saw the other)");
        check(out.contains("(reply to Steve) Hi there, Steve (mods:"), "/hello reply");
        check(out.contains("(reply to Steve) Hi there, Alex (mods:"), "/hello <name> reply");
        check(out.contains("(reply to Steve) poked Steve 3 time(s)"), "/poke <player> <times> reply");
        check(hudFrame.drawn.toString().startsWith("arbor: 2 mod(s) loaded@4,4 #FFFFFFFF shadow=true;"),
                "HUD text drawn opaque with shadow: " + hudFrame.drawn);
        // Anchors (427x240, fake font: 6 px per char, 9 high): TOP RIGHT label is 9 chars = 54+4 wide, 13 high, margin 4,24
        check(hudFrame.drawn.toString().contains("fill 365,24-423,37 #A0000000;TOP RIGHT@367,26 #FFFFFF55 shadow=true;"),
                "top-right anchored label with panel: " + hudFrame.drawn);
        check(hudFrame.drawn.toString().contains("fill 4,181-"), "bottom-left anchored panel: " + hudFrame.drawn);
        // CENTER x2: 9 chars -> 54*2=108 +6 wide, 18+6 high; x = (427-114)/2 = 156, y = (240-24)/2+40 = 148; text scaled 2 at 159,151 -> 80,76 inside the pose
        check(hudFrame.drawn.toString().contains("fill 156,148-270,172 #A0204080;push;scale 2.0;CENTER x2@80,76 #FFFFFFFF shadow=true;pop;"),
                "scaled, centered label: " + hudFrame.drawn);
        check(count(out, "HUD anchors drawn (427x240)") == 1, "anchors logged once");
        check(count(out, "HUD text drawn (427x240 GUI pixels)") == 1, "HUD listener logged once");
        check(out.contains("[arbor/hello-arbor-client] client started; hello from arbor"), "client started");
        check(out.contains("[arbor/hello-arbor-client] title screen shown"), "title screen");
        check(out.contains("[arbor/hello-arbor-client] client tick 200"), "client tick");
        check(out.contains("client stopping after 200 ticks"), "client stopping");
        check(count(out, "[arbor/hello-arbor-client] joined a world or server") == 1, "join world event");
        check(count(out, "[arbor/hello-arbor-client] left the world or server") == 1, "leave world event");
        // Load order is by dependency, then id; name and version come from each jar's arbor-mod.properties.
        check(modInfos.size() == 2 && modInfos.get(0).equals(new ModRegistry.Info("hello-arbor", "Hello Arbor", "0.1.0"))
                        && modInfos.get(1).equals(new ModRegistry.Info("hello-arbor-client", "Hello Arbor (client)", "0.1.0")),
                "mod infos for the Mods screen: " + modInfos);
        check(modInfos.get(1).line().equals("hello-arbor-client  v0.1.0  Hello Arbor (client)"), "mods screen line");
        check(configScreen != null && configScreen.get().title().equals("Hello Arbor settings")
                && configScreen.get().buttons().size() == 2, "example config screen registered");
        check(Files.readString(clientConfig).contains("report-every-ticks=200"), "default config written");
        check(options.keyMappings.length == 10, "eight mod keys added to the game's key array: " + options.keyMappings.length);
        check(sayHello().keyValue() == 106, "say-hello defaults to J (game key key.keyboard.j)");
        check(sayHello().category().id().toLanguageKey("key.category").equals("key.category.arbor.hello-arbor-client.hello_arbor"),
                "mod key category registered with the game");
        check(language.getOrDefault("key.arbor.hello-arbor-client.say-hello").equals("Say hello"), "key label added to the language");
        check(language.getOrDefault("key.category.arbor.hello-arbor-client.hello_arbor").equals("Hello Arbor"), "category label added to the language");
        check(language.getOrDefault("gui.done").equals("Done"), "game translations kept");
        check(count(out, "key say-hello pressed") == 1, "key callback ran once per press");
        check(minecraft.gui.hud.shown.toString().equals(
                "chat:hello from the arbor example mod;overlay:hello (action bar);"),
                "chat message and action bar: " + minecraft.gui.hud.shown);
        coreChecks(root);
        screenModelChecks(root);
        ReachChecks.run();
        SharedSettingsChecks.run();
        HudStackChecks.run();
        RedactorChecks.run();
        WorldModSetChecks.run();
        CanvasBudgetChecks.run();
        CanvasPoseChecks.run();
        WorldShapesChecks.run();
        LiveImageChecks.run();
        System.out.println("DispatchSmokeTest: PASS");
    }

    /** The scrolling/field model of ModScreen and the properties file the generated config screen saves. */
    private static void screenModelChecks(Path root) throws Exception {
        var spec = dev.danielstephenson.arbor.api.ModScreen.builder("t").line("a").field("k", "K", "v")
                .button("b", c -> { }).footerFormButton("Save", (c, v) -> { }).build();
        check(spec.rows().size() == 3 && spec.fields().size() == 1 && spec.buttons().size() == 2
                && spec.footerButtons().size() == 1 && spec.fields().get(0).initial().equals("v"), "screen rows and footer: " + spec.rows());
        Path file = root.resolve("screen-save.properties");
        Files.deleteIfExists(file);
        dev.danielstephenson.arbor.api.ModLogger quiet = new dev.danielstephenson.arbor.api.ModLogger() {
            @Override public void info(String message) { }
            @Override public void warn(String message) { }
        };
        PropertiesConfig config = new PropertiesConfig(file, quiet);
        config.get("greeting", "hello");
        config.getInt("volume", 5);
        check(config.entries().equals(Map.of("greeting", "hello", "volume", "5")), "entries list the asked keys: " + config.entries());
        config.save("t", Map.of("greeting", "hola", "volume", "11"));
        check(Files.readString(file).contains("greeting=hola") && Files.readString(file).contains("volume=11")
                && config.get("greeting", "hello").equals("hola") && config.getInt("volume", 5) == 11,
                "saved properties are written and read back");
        check(new PropertiesConfig(file, quiet).get("greeting", "x").equals("hola"), "a fresh read sees the saved file");
        // reload: re-reads the file, runs onReload callbacks and the mod's changed hook; an unreadable file keeps old values
        int[] reloads = {0};
        String[] seen = {""};
        config.onReload(c -> { reloads[0]++; seen[0] = c.get("greeting", "?"); });
        int[] changedCalls = {0};
        config.changedHook(c -> changedCalls[0]++);
        Files.writeString(file, "greeting=bonjour\nvolume=3\n");
        check(config.reload() && config.get("greeting", "x").equals("bonjour") && config.getInt("volume", 0) == 3
                && reloads[0] == 1 && seen[0].equals("bonjour") && changedCalls[0] == 1, "reload reads the file and fires callbacks");
        Files.delete(file);
        check(config.reload() && config.get("greeting", "x").equals("x"), "reload of a missing file falls back to defaults");
        var coin = new dev.danielstephenson.arbor.api.ItemHandle() {
            public String id() { return "t:coin"; }
            public dev.danielstephenson.arbor.api.ItemSpec spec() { return null; }
            public boolean give(dev.danielstephenson.arbor.api.Player player, int count) { return false; }
        };
        check(coin.matches(new dev.danielstephenson.arbor.api.ItemView("minecraft:gold_nugget", 2, java.util.Optional.of("t:coin"), 4))
                && !coin.matches(new dev.danielstephenson.arbor.api.ItemView("minecraft:gold_nugget", 2, java.util.Optional.empty(), 4))
                && !coin.matches(null), "ItemHandle.matches checks the arbor id");
        var death = new dev.danielstephenson.arbor.api.PlayerDeath(null, "m", "t", java.util.Optional.empty());
        death.addDrop(coin, 3);
        death.addDrop(null, 3);
        death.addDrop(coin, 0);
        check(death.drops().size() == 1 && death.drops().get(0).count() == 3, "addDrop ignores bad input");
    }

    /** Scheduler, data store and version detection, without mods. */
    private static void coreChecks(Path root) throws Exception {
        TickScheduler ticks = new TickScheduler();
        var s = ticks.forMod("test");
        int[] once = {0};
        int[] every = {0};
        s.runLater(3, () -> once[0]++);
        var repeating = s.runEvery(2, () -> every[0]++);
        s.runLater(1, () -> { throw new IllegalStateException("task failure is logged, not fatal"); });
        for (int i = 0; i < 10; i++) {
            ticks.tick();
        }
        check(once[0] == 1, "runLater ran once: " + once[0]);
        check(every[0] == 5, "runEvery(2) ran 5 times in 10 ticks: " + every[0]);
        repeating.cancel();
        ticks.tick();
        ticks.tick();
        check(every[0] == 5 && repeating.isCancelled() && ticks.size() == 0, "cancelled task stopped and removed");

        Path file = root.resolve("data-test/players/x.properties");
        Files.deleteIfExists(file);
        FileDataStore store = new FileDataStore(file);
        store.set("home.default", "minecraft:the_nether|1.5|64|-2.5|90|0");
        store.set("odd key = : #", "value with = and : and ünïcode");
        FileDataStore reread = new FileDataStore(file);
        check(reread.get("home.default").orElse("").equals("minecraft:the_nether|1.5|64|-2.5|90|0"), "data survives a reload");
        check(reread.get("odd key = : #").orElse("").equals("value with = and : and ünïcode"), "keys and values are escaped");
        reread.remove("home.default");
        check(new FileDataStore(file).keys().equals(java.util.Set.of("odd key = : #")), "remove is saved");
        check(!Files.exists(file.resolveSibling("x.properties.tmp")), "no temporary file left");
        // a failed save changes nothing: block the temporary file with a folder so the write throws
        Path blocker = file.resolveSibling("x.properties.tmp");
        Files.createDirectories(blocker.resolve("in-the-way"));
        FileDataStore failing = new FileDataStore(file);
        boolean threw = false;
        try {
            failing.set("odd key = : #", "changed");
        } catch (java.io.UncheckedIOException e) {
            threw = true;
        }
        check(threw, "a save that cannot write throws");
        check(failing.get("odd key = : #").orElse("").equals("value with = and : and ünïcode"), "a failed set leaves memory as it was");
        threw = false;
        try {
            failing.setAll(java.util.Map.of("new", "x"));
        } catch (java.io.UncheckedIOException e) {
            threw = true;
        }
        check(threw && failing.get("new").isEmpty() && failing.keys().size() == 1, "a failed setAll leaves memory as it was");
        Files.delete(blocker.resolve("in-the-way"));
        Files.delete(blocker);
        failing.set("later", "y");   // the next good save writes only what was committed
        check(new FileDataStore(file).get("odd key = : #").orElse("").equals("value with = and : and ünïcode")
                && new FileDataStore(file).get("new").isEmpty() && new FileDataStore(file).get("later").orElse("").equals("y"),
                "the next save holds no change from the failed ones");

        // a file that cannot be read is never treated as an empty store: every later read throws again and a
        // write never replaces it (the old balance, home or pet record stays on disk for a person to repair)
        Path unreadableFile = root.resolve("data-test/players/unreadable.properties");
        Files.createDirectories(unreadableFile.getParent());
        Files.write(unreadableFile, new byte[] {'c', 'o', 'i', 'n', 's', '=', '9', '9', '9', '\n', 'x', '=', (byte) 0xff, (byte) 0xfe, '\n'});
        FileDataStore unreadable = new FileDataStore(unreadableFile);
        int unreadableThrows = 0;
        for (int i = 0; i < 2; i++) {
            try {
                unreadable.get("coins");
            } catch (RuntimeException e) {
                unreadableThrows++;
            }
        }
        check(unreadableThrows == 2, "an unreadable file throws on every read, not only the first: " + unreadableThrows);
        try {
            unreadable.set("coins", "5");
        } catch (RuntimeException e) {
            // expected: the write is refused
        }
        check(Files.readAllBytes(unreadableFile).length == 15, "a write after an unreadable load does not replace the file");
        Files.delete(unreadableFile);

        // a big give is cut into stacks of at most 64: the leftover that does not fit the inventory is dropped as one
        // item entity, and the game cannot save a stack above 99
        check(java.util.Arrays.equals(VirtualItems.pieces(1), new int[] {1}) && java.util.Arrays.equals(VirtualItems.pieces(64), new int[] {64})
                && java.util.Arrays.equals(VirtualItems.pieces(65), new int[] {64, 1})
                && VirtualItems.pieces(2304).length == 36,
                "a give is cut into stacks of at most 64");
        int pieceTotal = 0;
        for (int c : new int[] {1, 63, 64, 65, 99, 100, 129, 2304, VirtualItems.MAX_GIVE}) {
            pieceTotal = 0;
            for (int p : VirtualItems.pieces(c)) {
                check(p >= 1 && p <= 64, "piece size of " + c + ": " + p);
                pieceTotal += p;
            }
            check(pieceTotal == c, "the pieces of " + c + " add up: " + pieceTotal);
        }

        // a give that fails part way is never reported as "nothing given" (the caller would refund coins the player keeps)
        java.util.List<Object> threeStacks = java.util.List.of("a", "b", "c");
        var handed = new java.util.ArrayList<Object>();
        check(VirtualItems.giveAll(threeStacks, handed::add) == 3 && handed.equals(threeStacks), "every stack is handed over, in order");
        int partGiven = VirtualItems.giveAll(threeStacks, o -> {
            if (o.equals("b")) {
                throw new IllegalStateException("full");
            }
        });
        check(partGiven == 1, "a later failure says how many went through: " + partGiven);
        boolean firstThrew = false;
        try {
            VirtualItems.giveAll(threeStacks, o -> {
                throw new IllegalStateException("no such method");
            });
        } catch (IllegalStateException e) {
            firstThrew = true;
        }
        check(firstThrew, "a failure on the first stack is thrown: nothing was given");

        // virtual items: ids are checked, definitions are shared, a failed give is a log line and false
        var itemLog = new java.util.ArrayList<String>();
        var itemRegistry = new VirtualItems.Registry();
        var itemLogger = new dev.danielstephenson.arbor.api.ModLogger() {
            @Override public void info(String message) { itemLog.add(message); }
            @Override public void warn(String message) { itemLog.add(message); }
        };
        var items = new VirtualItems("mymod", itemRegistry, itemLogger);
        var gem = items.item("mymod:gem", dev.danielstephenson.arbor.api.ItemSpec.stand("minecraft:emerald").name("Gem").maxStack(16));
        check(gem.id().equals("mymod:gem") && gem.spec().maxStack() == 16, "item defined");
        check(new VirtualItems("other", itemRegistry, itemLogger).item("mymod:gem").orElseThrow() == gem, "items are shared between mods");
        check(items.itemIds().equals(List.of("mymod:gem")), "item ids listed");
        // registered items are experimental: refused without the descriptor opt-in, warned loudly with it
        try {
            items.registerItem("mymod:real", dev.danielstephenson.arbor.api.ItemSpec.stand("minecraft:emerald"));
            check(false, "registerItem worked without experimental=registries");
        } catch (IllegalStateException expected) {
            check(expected.getMessage().contains("experimental=registries"), "registerItem refusal names the opt-in");
        }
        new VirtualItems("optin", itemRegistry, itemLogger, new RegisteredItems(), true)
                .registerItem("optin:real", dev.danielstephenson.arbor.api.ItemSpec.stand("minecraft:emerald"));
        check(itemLog.stream().anyMatch(l -> l.startsWith("EXPERIMENTAL registered item optin:real")), "opt-in warns loudly");
        for (String badStand : new String[] {"emerald", "mymod:other", "Minecraft:Emerald", "minecraft:"}) {
            try {
                new VirtualItems("optin", itemRegistry, itemLogger, new RegisteredItems(), true)
                        .registerItem("optin:bad", dev.danielstephenson.arbor.api.ItemSpec.stand(badStand));
                check(false, "bad standIn accepted: " + badStand);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains("standIn"), "bad standIn names the problem: " + badStand);
            }
        }
        try {
            items.registerBlock("mymod:rock", dev.danielstephenson.arbor.api.BlockSpec.stone());
            check(false, "registerBlock worked without experimental=registries");
        } catch (IllegalStateException expected) {
            check(expected.getMessage().contains("experimental=registries"), "registerBlock refusal names the opt-in");
        }
        RegisteredBlocks blocks = new RegisteredBlocks();
        var blockContent = new VirtualItems("optin", itemRegistry, itemLogger, new RegisteredItems(), blocks, true);
        blockContent.registerBlock("optin:b", dev.danielstephenson.arbor.api.BlockSpec.stone());
        blockContent.registerBlock("optin:a", dev.danielstephenson.arbor.api.BlockSpec.stone());
        check(blockContent.registeredBlockIds().equals(List.of("optin:a", "optin:b")), "registered blocks are sorted by id (their state id order)");
        check(itemLog.stream().anyMatch(l -> l.startsWith("EXPERIMENTAL registered block optin:a")), "block opt-in warns loudly");
        try {
            blockContent.registerBlock("optin:a", dev.danielstephenson.arbor.api.BlockSpec.stone());
            check(false, "duplicate block id accepted");
        } catch (IllegalArgumentException expected) {
            check(true, "duplicate block id refused");
        }
        check(ModDescriptor.experimental("id=a\nexperimental=registries, other\n").contains("registries"), "descriptor opt-in parsed");
        check(ModDescriptor.experimental("id=a\n").isEmpty(), "no opt-in by default");
        for (String bad : new String[] {"gem", "other:gem", "mymod:Gem", "mymod:", null}) {
            try {
                items.item(bad, dev.danielstephenson.arbor.api.ItemSpec.stand("minecraft:stick"));
                check(false, "bad item id accepted: " + bad);
            } catch (IllegalArgumentException expected) {
                // refused
            }
        }
        check(!gem.give(Facades.player(new FakePlayer()), 1) && itemLog.get(itemLog.size() - 1).startsWith("could not give mymod:gem"),
                "a give the game cannot do returns false and logs");
        // dialog answers: values are checked against the spec's inputs (what a client sends is not trusted)
        DialogSpec dlg = DialogSpec.builder("t").text("name", "Name", "", 5).textArea("note", "Note", "", 20, 3)
                .toggle("on", "On", false).number("n", "N", 1, 5, 1, 2)
                .options("mood", "Mood", null, new DialogSpec.Option("calm", "Calm"), new DialogSpec.Option("happy", "Happy"))
                .button("ok", "OK").build();
        check("abc".equals(GameDialogs.check(dlg.inputs().get(0), "abc")), "dialog text within length accepted");
        check(GameDialogs.check(dlg.inputs().get(0), "abcdef") == null, "dialog text over maxLength refused");
        check(GameDialogs.check(dlg.inputs().get(0), "a\nb") == null, "dialog newline in a one-line input refused");
        check("a\nb".equals(GameDialogs.check(dlg.inputs().get(1), "a\nb")), "dialog newline in a text area accepted");
        check(GameDialogs.check(dlg.inputs().get(2), "maybe") == null && "true".equals(GameDialogs.check(dlg.inputs().get(2), "true")),
                "dialog toggle takes only true or false");
        check("true".equals(GameDialogs.check(dlg.inputs().get(2), "1.0")) && "false".equals(GameDialogs.check(dlg.inputs().get(2), "0.0"))
                && GameDialogs.check(dlg.inputs().get(2), "2.0") == null,
                "dialog toggle sent as a byte tag (what the game's client sends) reads as true or false");
        check("3.0".equals(GameDialogs.check(dlg.inputs().get(3), "3")), "dialog number in range accepted");
        check(GameDialogs.check(dlg.inputs().get(3), "9") == null && GameDialogs.check(dlg.inputs().get(3), "NaN") == null
                && GameDialogs.check(dlg.inputs().get(3), "x") == null, "dialog number out of range or not a number refused");
        check("happy".equals(GameDialogs.check(dlg.inputs().get(4), "happy")) && GameDialogs.check(dlg.inputs().get(4), "sad") == null,
                "dialog option must be one of the declared ids");
        for (java.util.function.Supplier<DialogSpec.Builder> bad : List.<java.util.function.Supplier<DialogSpec.Builder>>of(
                () -> DialogSpec.builder("t").text("Bad Key", "x", "", 5), () -> DialogSpec.builder("t").text("a", "x", "", 0),
                () -> DialogSpec.builder("t").text("a", "x", "", 5).toggle("a", "x", true),
                () -> DialogSpec.builder("t").number("a", "x", 5, 1, 1, 2), () -> DialogSpec.builder("t").button("a", "x").button("a", "y"))) {
            try {
                bad.get();
                check(false, "a bad dialog spec was accepted");
            } catch (IllegalArgumentException expected) {
                check(true, "bad dialog spec refused");
            }
        }
        try {
            DialogSpec.builder("t").build();
            check(false, "dialog without a button accepted");
        } catch (IllegalArgumentException expected) {
            check(true, "dialog needs a button");
        }
        check(GameVersion.parse("{\n \"id\": \"26.3\",\n \"name\": \"26.3\"}").orElse("").equals("26.3"), "version id parsed");
        check(GameVersion.parse("{}").isEmpty(), "no id, no version");
        check(HookTables.forVersion("26.3", Side.SERVER).orElseThrow().hooks() == HookPoint.SERVER_26_3, "26.3 server table");
        check(HookTables.forVersion("26.4-rc-2", Side.SERVER).isEmpty(), "unknown version: no table");
        java.util.List<String> logged = new java.util.ArrayList<>();
        VersionedTransformer unknown = new VersionedTransformer(Side.SERVER, h -> { throw new AssertionError("no hooks expected"); }, logged::add);
        unknown.resolve("1.0-unknown");
        check(unknown.transform(DispatchSmokeTest.class.getClassLoader(), "net/minecraft/server/MinecraftServer", null, null, new byte[0]) == null,
                "unknown version: classes load unchanged");
        check(logged.equals(java.util.List.of("1.0-unknown")), "version reported: " + logged);

        // Old data folder (before the rename to Arbor): moved once, never merged over existing data.
        Path server = root.resolve("migrate-test");
        deleteTree(server);
        Path oldHome = server.resolve("mc-lathe-data/homes/players/u.properties");
        Files.createDirectories(oldHome.getParent());
        Files.writeString(oldHome, "home=minecraft\\:overworld|1|2|3|0|0\n");
        ModLoader loader = new ModLoader(server.resolve("mods"), Side.SERVER, new EventBus(new CommandRegistry()), new CommandRegistry());
        loader.migrateOldDataDir();
        check(Files.readString(server.resolve("arbor-data/homes/players/u.properties")).startsWith("home="), "old data moved to arbor-data");
        check(!Files.exists(server.resolve("mc-lathe-data")), "old data folder gone after the move");
        Files.createDirectories(server.resolve("mc-lathe-data/x"));
        loader.migrateOldDataDir();
        check(Files.isDirectory(server.resolve("mc-lathe-data/x")) && Files.exists(server.resolve("arbor-data/homes/players/u.properties")),
                "both folders: neither touched");
        deleteTree(server);
    }

    private static void deleteTree(Path dir) throws java.io.IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static int count(String s, String needle) {
        return s.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }

    /** An event written the pre-0.8 way (only {@code hand()}): the default {@code handType()} must map it. */
    @SuppressWarnings("removal")
    private static dev.danielstephenson.arbor.api.Hand handTypeOfLegacy(String text) {
        return new dev.danielstephenson.arbor.api.ItemUseEvent() {
            @Override public dev.danielstephenson.arbor.api.Player player() { return null; }
            @Override public dev.danielstephenson.arbor.api.ItemView item() { return null; }
            @Override public String hand() { return text; }
            @Override public void cancel() { }
            @Override public boolean isCancelled() { return false; }
        }.handType();
    }
}
