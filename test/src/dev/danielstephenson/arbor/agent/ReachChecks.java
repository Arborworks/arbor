package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.Box;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.PlayerMove;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Offline checks of the server-reach pieces that do not need the game: the block interaction event
 * (stand-ins with the 26.3 method names), the throttled move check, the area helpers built on it, and
 * the sidebar line names. Boss bars and the sidebar objective drive game classes and are proven on a
 * real server by scripts/run-test-server.sh.
 */
final class ReachChecks {
    private ReachChecks() {}

    /** ServerPlayer stand-in whose position the test changes. */
    public static final class Walker {
        private final String name;
        private final UUID id;
        double x;
        double y = -60;
        double z = 7;
        String dimension = "minecraft:overworld";

        Walker(String name, long id) {
            this.name = name;
            this.id = new UUID(7, id);
        }

        public String getPlainTextName() { return name; }
        public UUID getUUID() { return id; }
        public double getX() { return x; }
        public double getY() { return y; }
        public double getZ() { return z; }
        public float getYRot() { return 0; }
        public float getXRot() { return 0; }
        public Lvl level() { return new Lvl(dimension); }
        public Object getItemInHand(Hand hand) { return new EmptyStack(); }
    }

    /** ItemStack stand-in: an empty stack. */
    public static final class EmptyStack {
        public boolean isEmpty() { return true; }
    }

    /** Level stand-in: dimension() and, for blocks, getBlockState(pos).getBlock(). */
    public static final class Lvl {
        private final String dimension;

        Lvl(String dimension) {
            this.dimension = dimension;
        }

        public Lvl dimension() { return this; }
        public String identifier() { return dimension; }
        public Lvl getBlockState(Object pos) { return this; }
        public Object getBlock() { return this; }
    }

    /** BlockPos stand-in (also a mutable one: the fields can change after the hook). */
    public static final class Pos {
        int x, y, z;
        Pos(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public int getX() { return x; }
        public int getY() { return y; }
        public int getZ() { return z; }
    }

    /** Vec3, Direction, ServerExplosion and PistonStructureResolver stand-ins for the world protection events. */
    public static final class Vec { public double x() { return 5.5; } public double y() { return 64; } public double z() { return -2.5; } }
    public static final class Dir { public String getName() { return "east"; } }
    public static final class Blast {
        public Lvl level() { return new Lvl("minecraft:overworld"); }
        public Vec center() { return new Vec(); }
        public float radius() { return 4f; }
        public Object getDirectSourceEntity() { return null; }
    }
    public static final class Resolver {
        final Dir dir;
        Resolver(Dir dir) { this.dir = dir; }
        public Dir getPushDirection() { return dir; }
        public List<Object> getToPush() { return List.of(new Pos(1, 2, 3), new Pos(2, 2, 3)); }
        public List<Object> getToDestroy() { return List.of(new Pos(3, 2, 3)); }
    }

    /** MinecraftServer stand-in: getPlayerList().getPlayers(). */
    public static final class Srv {
        final List<Object> players = new ArrayList<>();

        public Srv getPlayerList() { return this; }
        public List<Object> getPlayers() { return players; }
    }

    /** MenuProvider (a block entity) and AbstractContainerMenu stand-in: getDisplayName().getString(), getBlockPos(), getType(). */
    public static final class Prov {
        private final String title;

        Prov(String title) {
            this.title = title;
        }

        public Prov getDisplayName() { return this; }
        public String getString() { return title; }
        public DispatchSmokeTest.FakeBlockPos getBlockPos() { return new DispatchSmokeTest.FakeBlockPos(-60); }
        public Object getType() { return this; }
    }

    /** InteractionHand stand-in: name(). */
    public enum Hand { MAIN_HAND, OFF_HAND }

    /** Sounds, particles and name tags: argument checks, team names and the 0.8.0 defaults of the API. */
    static void effectsChecks() {
        for (Runnable bad : new Runnable[] {
                () -> GameEffects.checkParticleArgs(0, 0, 0), () -> GameEffects.checkParticleArgs(1001, 0, 0),
                () -> GameEffects.checkParticleArgs(1, -1, 0), () -> GameEffects.checkParticleArgs(1, 0, Double.NaN),
                () -> GameEffects.checkSoundArgs(-1f, 1f), () -> GameEffects.checkSoundArgs(1f, Float.NaN)}) {
            boolean threw = false;
            try {
                bad.run();
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "a bad sound or particle argument is refused");
        }
        GameEffects.checkParticleArgs(1000, 0, 0);
        GameEffects.checkSoundArgs(0f, 2f);
        String team = GameNameTags.teamName(new UUID(1, 0x1234abcdL));
        check(team.startsWith("arbor_") && team.length() <= 16, "the team name is short and Arbor-owned: " + team);
        check(!team.equals(GameNameTags.teamName(new UUID(1, 0x1235abcdL))), "team names differ per player");
        dev.danielstephenson.arbor.api.Player bare = (dev.danielstephenson.arbor.api.Player) java.lang.reflect.Proxy.newProxyInstance(
                ReachChecks.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Player.class},
                (proxy, method, args) -> method.isDefault()
                        ? java.lang.invoke.MethodHandles.privateLookupIn(dev.danielstephenson.arbor.api.Player.class,
                                java.lang.invoke.MethodHandles.lookup()).unreflectSpecial(method, dev.danielstephenson.arbor.api.Player.class)
                                .bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args)
                        : null);
        try {
            bare.playSound("minecraft:block.note_block.pling", 1f, 1f);
            check(false, "the default playSound throws");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("needs Arbor 0.8.0 or later"), "the default playSound names the version: " + e.getMessage());
        }
    }

    static void run() {
        effectsChecks();
        EventBus bus = new EventBus(new CommandRegistry());
        Events events = bus.events("reach-smoke");
        List<String> seen = new ArrayList<>();
        events.onBeforeBlockInteract(e -> {
            seen.add(e.player().name() + " " + e.blockId() + " " + e.pos() + " " + e.dimension() + " " + e.hand());
            if (e.hand().equals("OFF_HAND")) {
                e.cancel();
            }
        });
        events.onBeforeEntityInteract(e -> {
            seen.add("entity " + e.player().name() + " " + e.target().typeId() + " " + e.hand() + " " + e.item().count()
                    + " tagged " + e.target().hasTag("no_touch"));
            if (e.target().hasTag("no_touch")) {
                e.cancel();
            }
        });
        events.onBeforeMount(e -> {
            seen.add("mount " + e.rider().typeId() + " " + e.vehicle().typeId() + " " + e.player().isPresent());
            if (e.vehicle().hasTag("no_ride")) {
                e.cancel();
            }
        });
        events.onBeforeEntityBreed(e -> {
            seen.add("breed " + e.parent().typeId() + " " + e.partner().typeId());
            if (e.parent().hasTag("no_breed")) {
                e.cancel();
            }
        });
        events.onEntityBreed(e -> seen.add("bred " + e.parent().typeId() + " " + e.partner().typeId() + " " + e.child().typeId()));
        List<String> chats = new ArrayList<>();
        events.onChatFormat(e -> chats.add(e.player().name() + " " + e.original() + " -> " + e.content().plain()));
        List<PlayerMove> moves = new ArrayList<>();
        events.onPlayerMove(moves::add);
        Box area = Box.of(10, -64, 10, 5, 320, 5);   // corners in any order
        events.onEnterArea("test", "minecraft:overworld", area, p -> seen.add("enter " + p.name()));
        events.onLeaveArea("test", "minecraft:overworld", area, p -> seen.add("leave " + p.name()));
        List<String> menus = new ArrayList<>();
        events.onBeforeContainerOpen(e -> {
            if (e.title().equals("Barrel")) {
                e.cancel();
            }
        });
        events.onContainerOpen(e -> menus.add(e.player().name() + " " + e.menuType() + " " + e.title() + " " + e.pos().orElseThrow()));
        ArborBridge.install(bus);

        Walker steve = new Walker("Steve", 1);
        Object[] main = {new Lvl("minecraft:overworld"), Hand.MAIN_HAND, new DispatchSmokeTest.FakeHit()};
        Object[] off = {new Lvl("minecraft:overworld"), Hand.OFF_HAND, new DispatchSmokeTest.FakeHit()};
        check(!ArborBridge.cancel(HookPoint.BEFORE_BLOCK_INTERACT, steve, main), "main hand interaction allowed");
        check(ArborBridge.cancel(HookPoint.BEFORE_BLOCK_INTERACT, steve, off), "off hand interaction cancelled by the listener");
        check(seen.equals(List.of("Steve minecraft:oak_trapdoor 3, -61, -7 minecraft:overworld MAIN_HAND",
                "Steve minecraft:oak_trapdoor 3, -61, -7 minecraft:overworld OFF_HAND")), "interaction facade: " + seen);
        seen.clear();
        DispatchSmokeTest.FakeEntity cow = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_ENTITY_INTERACT, steve, new Object[] {cow, Hand.MAIN_HAND}), "entity interact allowed");
        cow.addTag("no_touch");
        check(ArborBridge.cancel(HookPoint.BEFORE_ENTITY_INTERACT, steve, new Object[] {cow, Hand.OFF_HAND}), "tagged entity interact cancelled");
        check(seen.equals(List.of("entity Steve minecraft:pig MAIN_HAND 0 tagged false",
                "entity Steve minecraft:pig OFF_HAND 0 tagged true")), "entity interaction facade: " + seen);
        seen.clear();

        // Mounting: the rider is the subject, the vehicle the second argument; a tagged vehicle refuses
        DispatchSmokeTest.FakeEntity boat = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_MOUNT, cow, boat), "mount allowed");
        boat.addTag("no_ride");
        check(ArborBridge.cancel(HookPoint.BEFORE_MOUNT, cow, boat), "tagged vehicle: mount cancelled");
        check(seen.equals(List.of("mount minecraft:pig minecraft:pig false", "mount minecraft:pig minecraft:pig false")),
                "mount facade: " + seen);
        seen.clear();
        // Breeding: cancel resets love on both parents (else the breed goal retries every tick); observe sees the child
        DispatchSmokeTest.FakeEntity mate = new DispatchSmokeTest.FakeEntity();
        DispatchSmokeTest.FakeEntity baby = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_BREED, cow, mate), "breeding allowed");
        check(cow.loveResets == 0 && mate.loveResets == 0, "an allowed breeding keeps love");
        cow.addTag("no_breed");
        check(ArborBridge.cancel(HookPoint.BEFORE_BREED, cow, mate), "tagged parent: breeding cancelled");
        check(cow.loveResets == 1 && mate.loveResets == 1, "a cancelled breeding resets love on both parents");
        ArborBridge.cancel(HookPoint.ENTITY_BRED, cow, new Object[] {mate, baby});
        check(seen.equals(List.of("breed minecraft:pig minecraft:pig", "breed minecraft:pig minecraft:pig",
                "bred minecraft:pig minecraft:pig minecraft:pig")), "breed facade: " + seen);
        check(cow.loveResets == 1, "the observe-only hook never resets love");
        seen.clear();
        // Chat formatting: unchanged content leaves the arguments alone (the signed message is never touched)
        Object[] chatArgs = {new DispatchSmokeTest.FakeListener(), new DispatchSmokeTest.FakeChat("hello"),
                new DispatchSmokeTest.FakeComponent("hello")};
        Object keep = chatArgs[2];
        ArborBridge.rewriteArgs(HookPoint.CHAT_FORMAT, chatArgs);
        check(chats.size() == 1 && chats.get(0).endsWith("hello -> hello"), "chat format facade: " + chats);
        check(chatArgs[2] == keep, "unchanged chat: the component is not replaced");

        check(!ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Chest")), "chest allowed");
        check(ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Barrel")), "barrel cancelled by title");
        check(!ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, null), "no provider: no event, no cancel");
        ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Chest"));
        ArborBridge.fire(HookPoint.CONTAINER_OPEN, steve, new Prov("ignored"));
        check(menus.equals(List.of("Steve minecraft:generic_9x3 Chest 3, -60, -7")), "container open facade: " + menus);
        // Moves: every 5th tick, only when the block changed; a player moving every tick gives 2 events in 10 ticks.
        Srv server = new Srv();
        server.players.add(steve);
        for (int tick = 1; tick <= 10; tick++) {
            steve.x = tick * 0.5;           // a new block every other tick
            ArborBridge.fire(HookPoint.SERVER_TICK, server);
        }
        check(moves.size() == 2, "10 ticks, 2 checks, 2 moves: " + moves.size());
        check(moves.get(0).from().isEmpty() && moves.get(1).from().isPresent(), "first sight has no from");
        check(moves.get(1).from().orElseThrow().blockPos().x() == 2 && moves.get(1).to().blockPos().x() == 5,
                "block positions: " + moves);
        steve.x = 5.9;                      // same block (5) as at the last check: nothing
        tickTimes(server, 5);
        check(moves.size() == 2, "same block: no event");
        // Area x 5..10: Steve is inside since the first check; walk out, in, to the nether and back, disconnect inside.
        check(seen.equals(List.of("enter Steve")), "first sight inside the area: entered once: " + seen);
        steve.x = 20;
        tickTimes(server, 5);
        check(seen.equals(List.of("enter Steve", "leave Steve")), "walked out: left once: " + seen);
        steve.x = 7;
        tickTimes(server, 5);
        steve.x = 8;
        tickTimes(server, 5);
        check(seen.equals(List.of("enter Steve", "leave Steve", "enter Steve")), "walked in, moved inside: entered once more: " + seen);
        steve.dimension = "minecraft:the_nether";
        tickTimes(server, 5);
        check(seen.size() == 4 && seen.get(3).equals("leave Steve"), "other dimension, same x/z, counts as outside: " + seen);
        steve.dimension = "minecraft:overworld";
        tickTimes(server, 5);
        check(seen.size() == 5 && seen.get(4).equals("enter Steve"), "back: entered again: " + seen);
        ArborBridge.fire(HookPoint.PLAYER_LEFT, steve);
        check(seen.size() == 6 && seen.get(5).equals("leave Steve"), "disconnect inside: leave fires: " + seen);
        ArborBridge.fire(HookPoint.PLAYER_LEFT, steve);
        check(seen.size() == 6, "a second leave does not fire twice");

        check(Box.of(1, 2, 3, 1, 2, 3).contains(new BlockPos(1, 2, 3)), "box corners are inclusive");
        check(!area.contains(new BlockPos(4, 0, 6)), "outside the box");
        check(GameSidebar.unique(java.util.Arrays.asList("a", "b", "a", null, null)).equals(List.of("a", "b", "a ", " ", "  ")),
                "sidebar lines: equal ones kept apart");
        worldProtection();
        System.out.println("ReachChecks: PASS");
    }

    /** A8: explosion list edits and cancel, the piston gate, and fire (a reused mutable position is copied). */
    private static void worldProtection() {
        EventBus bus = new EventBus(new CommandRegistry());
        Events events = bus.events("world-smoke");
        List<String> seen = new ArrayList<>();
        events.onBeforeExplosion(e -> {
            seen.add("boom " + e.dimension() + " " + e.center().blockPos() + " r" + e.radius() + " " + e.blocks());
            e.blocks().removeIf(b -> b.y() < 0);
            if (e.blocks().size() == 1) {
                e.cancel();
            }
        });
        events.onBeforePistonMove(e -> {
            seen.add("piston " + e.pos() + " " + e.direction() + " " + e.extending() + " " + e.moved() + " " + e.destroyed());
            if (e.moved().size() == 2) {
                e.cancel();
            }
        });
        events.onBeforeFireSpread(e -> {
            seen.add(e.kind() + " " + e.pos() + " " + e.blockId() + " " + e.from().map(Object::toString).orElse("-"));
            if (e.pos().x() == 7) {
                e.cancel();
            }
        });
        ArborBridge.install(bus);

        List<Object> blocks = new ArrayList<>(List.of(new Pos(1, 1, 1), new Pos(2, -5, 2), new Pos(3, 3, 3)));
        ArborBridge.fire(HookPoint.BEFORE_EXPLOSION, new Blast(), blocks);
        check(blocks.size() == 2 && ((Pos) blocks.get(1)).x == 3, "explosion: the removed block is out of the game's list");
        check(seen.get(0).equals("boom minecraft:overworld 5, 64, -3 r4.0 [1, 1, 1, 2, -5, 2, 3, 3, 3]"), "explosion facade: " + seen);
        blocks.remove(0);
        ArborBridge.fire(HookPoint.BEFORE_EXPLOSION, new Blast(), blocks);
        check(blocks.isEmpty(), "explosion: cancel clears the game's list");

        Dir east = new Dir();
        Object[] args = {new Lvl("minecraft:overworld"), new Pos(0, 2, 3), east};
        check(ArborBridge.gate(1, HookPoint.BEFORE_PISTON_MOVE, new Resolver(east), args) == 0, "piston: cancelled gate gives 0");
        check(seen.get(2).equals("piston 0, 2, 3 east true [1, 2, 3, 2, 2, 3] [3, 2, 3]"), "piston facade: " + seen.get(2));
        check(ArborBridge.gate(1, HookPoint.BEFORE_FIRE_IGNITE, new Object(),
                new Object[] {new Lvl("minecraft:overworld"), new Pos(7, 1, 1), new Pos(6, 1, 1)}) == 0, "fire: cancelled gate gives 0");
        Pos moving = new Pos(8, 1, 1);
        check(ArborBridge.gate(5, HookPoint.BEFORE_FIRE_IGNITE, new Object(),
                new Object[] {new Lvl("minecraft:overworld"), moving, new Pos(6, 1, 1)}) == 5, "fire: allowed gate keeps the odds");
        moving.x = 7;   // the game reuses the position: the event must have copied it
        check(ArborBridge.cancel(HookPoint.BEFORE_FIRE_BURN, new Object(), new Object[] {new Lvl("minecraft:overworld"), new Pos(7, 0, 0)}),
                "fire burn cancelled");
        check(seen.get(3).startsWith("ignite 7, 1, 1 ") && seen.get(3).endsWith(" 6, 1, 1"), "fire facade: " + seen.get(3));
        check(seen.get(4).startsWith("ignite 8, 1, 1 "), "mutable position copied: " + seen.get(4));
        check(seen.get(5).startsWith("burn 7, 0, 0 ") && seen.get(5).endsWith(" -"), "burn facade: " + seen.get(5));
    }

    private static void tickTimes(Srv server, int n) {
        for (int i = 0; i < n; i++) {
            ArborBridge.fire(HookPoint.SERVER_TICK, server);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
