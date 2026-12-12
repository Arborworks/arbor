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

    static void run() {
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
        System.out.println("ReachChecks: PASS");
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
