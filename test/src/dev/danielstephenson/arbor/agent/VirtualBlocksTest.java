package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BlockInteractEvent;
import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.CancellableBlockEvent;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ExplosionEvent;
import dev.danielstephenson.arbor.api.PistonMoveEvent;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemView;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Scheduler;
import dev.danielstephenson.arbor.api.Server;
import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.api.VirtualBlock;
import dev.danielstephenson.arbor.api.VirtualBlockRecord;
import dev.danielstephenson.arbor.api.VirtualBlockSpec;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Virtual blocks without the game: the record store (round trip, atomic files, bad files kept), the state matching
 * and the whole place / use / break / stale flow against a fake world that implements Server.blockState and
 * setBlockState (the game-backed versions are proven by scripts/run-test-vblocks.sh on a real server).
 */
public final class VirtualBlocksTest {
    private static final Map<String, String> WORLD = new HashMap<>();
    private static final Set<String> UNLOADED = new HashSet<>();
    private static final Map<String, Consumer<?>> LISTENERS = new HashMap<>();
    private static final List<Runnable> LATER = new ArrayList<>();
    private static final List<String> LOG = new ArrayList<>();
    private static final List<String> DROPS = new ArrayList<>();

    private static String key(Location l) {
        BlockPos p = l.blockPos();
        return l.dimension() + " " + p.x() + " " + p.y() + " " + p.z();
    }

    private static final Server SERVER = (Server) Proxy.newProxyInstance(Server.class.getClassLoader(), new Class<?>[] {Server.class}, (p, m, a) ->
            switch (m.getName()) {
                case "blockState" -> UNLOADED.contains(key((Location) a[0])) ? Optional.empty()
                        : Optional.of(WORLD.getOrDefault(key((Location) a[0]), "minecraft:air"));
                case "setBlockState" -> {
                    if (UNLOADED.contains(key((Location) a[0]))) {
                        yield false;
                    }
                    String s = (String) a[1];
                    // a "real" game state lists every property: add powered=false to buttons, like the game's canonical form
                    WORLD.put(key((Location) a[0]), s.equals("minecraft:crimson_button[face=floor,facing=north]") ? s + ",powered=false".replace("]", "") + "]" : s);
                    yield true;
                }
                case "toString" -> "fake server";
                default -> throw new UnsupportedOperationException(m.getName());
            });

    @SuppressWarnings("unchecked")
    private static final Events EVENTS = (Events) Proxy.newProxyInstance(Events.class.getClassLoader(), new Class<?>[] {Events.class}, (p, m, a) -> {
        LISTENERS.put(m.getName(), (Consumer<?>) a[0]);
        return null;
    });

    private static final Scheduler SCHEDULER = (Scheduler) Proxy.newProxyInstance(Scheduler.class.getClassLoader(), new Class<?>[] {Scheduler.class}, (p, m, a) -> {
        LATER.add((Runnable) a[1]);
        return null;
    });

    private static final ModLogger LOGGER = new ModLogger() {
        @Override public void info(String message) { LOG.add(message); }
        @Override public void warn(String message) { LOG.add("WARN " + message); }
    };

    private static ItemHandle item(String id) {
        return (ItemHandle) Proxy.newProxyInstance(ItemHandle.class.getClassLoader(), new Class<?>[] {ItemHandle.class}, (p, m, a) ->
                switch (m.getName()) {
                    case "id" -> id;
                    case "drop" -> {
                        DROPS.add(id + " at " + key((Location) a[0]));
                        yield Optional.empty();
                    }
                    case "give" -> {
                        DROPS.add("give " + id);
                        yield true;
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static Player player(String held, boolean creative) {
        ItemView view = held == null ? new ItemView("minecraft:air", 0, Optional.empty()) : new ItemView("minecraft:gold_block", 1, Optional.of(held));
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class}, (p, m, a) ->
                switch (m.getName()) {
                    case "name", "toString" -> "Tester";
                    case "heldItem" -> view;
                    case "creative" -> creative;
                    case "location" -> new Location("minecraft:overworld", 0, 0, 0, 90f, 0f);
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static final class Cancel implements CancellableBlockEvent {
        final Player player;
        final BlockPos pos;
        boolean cancelled;

        Cancel(Player player, BlockPos pos) {
            this.player = player;
            this.pos = pos;
        }

        @Override public Player player() { return player; }
        @Override public BlockPos pos() { return pos; }
        @Override public String dimension() { return "minecraft:overworld"; }
        @Override public void cancel() { cancelled = true; }
        @Override public boolean isCancelled() { return cancelled; }
    }

    private static VirtualBlocks mod(Path dir) {
        LISTENERS.clear();
        return new VirtualBlocks("demo", Side.SERVER, dir, LOGGER, EVENTS, SCHEDULER, () -> SERVER, id -> item(id));
    }

    @SuppressWarnings("unchecked")
    private static <T> Consumer<T> listener(String name) {
        return (Consumer<T>) LISTENERS.get(name);
    }

    private static void tick(int n) {
        for (int i = 0; i < n; i++) {
            VirtualBlocksTest.<Server>listener("onTick").accept(SERVER);
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("vblocks-test");
        try {
            matching();
            store(dir.resolve("store"));
            flow(dir.resolve("flow"));
        } finally {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
        System.out.println("VirtualBlocksTest: PASS");
    }

    private static void matching() {
        check(VirtualBlockStore.matches("minecraft:gold_block", "minecraft:gold_block", List.of()), "same plain block");
        check(!VirtualBlockStore.matches("minecraft:gold_block", "minecraft:air", List.of()), "air is not the stand-in");
        check(!VirtualBlockStore.matches("minecraft:gold_block", "minecraft:raw_gold_block", List.of()), "another block");
        check(VirtualBlockStore.matches("minecraft:crimson_button[face=floor,facing=north,powered=false]",
                "minecraft:crimson_button[face=floor,facing=north,powered=true]", List.of("powered")), "an ignored property may change");
        check(!VirtualBlockStore.matches("minecraft:crimson_button[face=floor,facing=north,powered=false]",
                "minecraft:crimson_button[face=floor,facing=east,powered=false]", List.of("powered")), "a turned stand-in is stale");
        check(VirtualBlockStore.matches("minecraft:crafter[crafting=true]", "minecraft:crafter[crafting=true,orientation=north_up]", List.of()),
                "extra properties in the world are fine");
    }

    private static void store(Path dir) throws Exception {
        VirtualBlockStore s = new VirtualBlockStore(dir, "demo", LOGGER);
        check(s.load() == 0 && s.size() == 0, "nothing on disk yet");
        s.put(new VirtualBlockRecord("demo:a", "minecraft:overworld", 3, 64, -5, "minecraft:gold_block"));
        s.put(new VirtualBlockRecord("demo:b", "minecraft:overworld", -700, 10, 900, "minecraft:crafter[crafting=true]"));
        s.put(new VirtualBlockRecord("demo:a", "minecraft:the_nether", 0, 1, 0, "minecraft:gold_block"));
        check(s.size() == 3 && s.isDirty(), "three records, dirty");
        check(s.flush() && !s.isDirty(), "flushed");
        List<String> files;
        try (var w = Files.walk(dir)) {
            files = w.filter(Files::isRegularFile).map(f -> dir.relativize(f).toString()).sorted().toList();
        }
        check(files.size() == 3 && files.stream().noneMatch(f -> f.endsWith(".tmp")), "one file per region, no temp file left: " + files);
        // a stray temp file (a crash between the write and the rename) must not matter, and is cleaned up
        Path stray = dir.resolve("minecraft_overworld").resolve("r.0.0.json.tmp");
        Files.writeString(stray, "{\"half");
        VirtualBlockStore t = new VirtualBlockStore(dir, "demo", LOGGER);
        check(t.load() == 0 && t.size() == 3 && !Files.exists(stray), "reloaded 3 records, stray temp file removed");
        check(t.get("minecraft:overworld", -700, 10, 900).state().equals("minecraft:crafter[crafting=true]"), "record content round-trips");
        check(t.remove("minecraft:overworld", 3, 64, -5) && t.flush(), "removed one");
        check(!Files.exists(dir.resolve("minecraft_overworld").resolve("r.0.-1.json")), "a region with no records has no file");
        // an unreadable file is kept, never deleted, and does not stop the others
        Path bad = dir.resolve("minecraft_the_nether").resolve("r.0.0.json");
        Files.writeString(bad, "{ not json");
        VirtualBlockStore u = new VirtualBlockStore(dir, "demo", LOGGER);
        u.load();
        check(u.size() == 1 && !Files.exists(bad), "bad file skipped");
        try (var w = Files.list(bad.getParent())) {
            check(w.anyMatch(f -> f.getFileName().toString().contains(".bad-")), "bad file kept under a .bad- name");
        }
        // a record of another mod's namespace in the file is counted bad, not loaded
        Files.writeString(dir.resolve("minecraft_overworld").resolve("r.5.5.json"),
                "{\"format\":1,\"dimension\":\"minecraft:overworld\",\"region\":[5,5],\"blocks\":[{\"x\":1,\"y\":2,\"z\":3,\"id\":\"other:x\",\"state\":\"minecraft:stone\"}]}");
        VirtualBlockStore v = new VirtualBlockStore(dir, "demo", LOGGER);
        check(v.load() == 1 && v.size() == 1, "foreign-namespace record skipped");
    }

    private static void flow(Path dir) throws Exception {
        WORLD.clear();
        LOG.clear();
        DROPS.clear();
        VirtualBlocks m = mod(dir);
        List<VirtualBlockRecord> stale = new ArrayList<>();
        VirtualBlock vault = m.define("demo:vault", VirtualBlockSpec.stand("minecraft:gold_block").item("demo:vault_item"))
                .onStale(stale::add);
        Location at = new Location("minecraft:overworld", 10.5, 64.5, 10.5, 0f, 0f);
        check(vault.place(at, null, false), "place");
        check(vault.isAt(at) && m.records().size() == 1, "record exists after place");
        refused(() -> vault.place(at, "minecraft:stone", false), "a state of another block");
        Location adopted = new Location("minecraft:overworld", 11.5, 64.5, 10.5, 0f, 0f);
        vault.adopt(adopted, null);   // written without looking: the world holds air there, so the sweep drops it
        check(m.records().size() == 2, "adopt wrote a record without judging the world");
        tick(SWEEP_TICKS);
        check(m.records().size() == 1 && stale.size() == 1, "an adopted record the world does not back is dropped by the sweep");
        stale.clear();

        // a piston, explosion or /setblock replaces the block: the next look drops the record and leaves the block alone
        WORLD.put(key(at), "minecraft:air");
        check(!vault.isAt(at), "stale: world holds air");
        check(m.records().isEmpty() && stale.size() == 1 && !WORLD.containsKey("x"), "stale record dropped and reported");
        check(WORLD.get(key(at)).equals("minecraft:air"), "the block was left alone");

        // placing from the item: the game places the stand-in, the mod's handler decides the final state
        vault.onPlace(ev -> ev.pos().y() > 100 ? null : "minecraft:gold_block");
        Location low = new Location("minecraft:overworld", 20.5, 64.5, 20.5, 0f, 0f);
        WORLD.put(key(low), "minecraft:gold_block");
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockPlace").accept(new Cancel(player("demo:vault_item", false), new BlockPos(20, 64, 20)));
        runLater();
        check(vault.isAt(low), "item placement wrote a record");
        Location high = new Location("minecraft:overworld", 30.5, 120.5, 30.5, 0f, 0f);
        WORLD.put(key(high), "minecraft:gold_block");
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockPlace").accept(new Cancel(player("demo:vault_item", false), new BlockPos(30, 120, 30)));
        runLater();
        check(!vault.isAt(high) && WORLD.get(key(high)).equals("minecraft:air") && DROPS.contains("give demo:vault_item"),
                "a refused placement removes the block and gives the item back");
        // a plain item never makes a virtual block
        WORLD.put(key(high), "minecraft:gold_block");
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockPlace").accept(new Cancel(player(null, false), new BlockPos(30, 120, 30)));
        check(LATER.isEmpty(), "a plain gold block item is not a vault");

        // use
        List<String> used = new ArrayList<>();
        vault.onUse(ev -> {
            used.add(ev.record().id());
            ev.cancel();
        });
        BlockInteractEvent use = interact(low);
        VirtualBlocksTest.<BlockInteractEvent>listener("onBeforeBlockInteract").accept(use);
        check(used.equals(List.of("demo:vault")) && use.isCancelled(), "use handler ran and cancelled the vanilla use");
        VirtualBlocksTest.<BlockInteractEvent>listener("onBeforeBlockInteract").accept(interact(new Location("minecraft:overworld", 99.5, 64.5, 99.5, 0f, 0f)));
        check(used.size() == 1, "a block with no record is not dispatched");

        // break: survival drops the mod item, not the stand-in; creative drops nothing; the record goes
        Cancel brk = new Cancel(player(null, false), new BlockPos(20, 64, 20));
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockBreak").accept(brk);
        check(brk.cancelled && !vault.isAt(low) && WORLD.get(key(low)).equals("minecraft:air"), "break removed block and record, vanilla drop cancelled");
        check(DROPS.contains("demo:vault_item at " + key(low)), "mod item dropped: " + DROPS);
        DROPS.clear();
        vault.place(low, null, false);
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockBreak").accept(new Cancel(player(null, true), new BlockPos(20, 64, 20)));
        check(DROPS.isEmpty(), "creative break drops nothing");
        vault.place(low, null, false);
        vault.onBreak(CancellableBlockEvent::cancel);
        Cancel kept = new Cancel(player(null, false), new BlockPos(20, 64, 20));
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockBreak").accept(kept);
        check(vault.isAt(low) && WORLD.get(key(low)).equals("minecraft:gold_block"), "a handler that cancels keeps block and record");
        // a stale record at break time: the vanilla break proceeds untouched
        vault.onBreak(null);
        WORLD.put(key(low), "minecraft:emerald_block");
        Cancel stalebrk = new Cancel(player(null, false), new BlockPos(20, 64, 20));
        VirtualBlocksTest.<CancellableBlockEvent>listener("onBeforeBlockBreak").accept(stalebrk);
        check(!stalebrk.cancelled && !vault.isAt(low), "stale record at break: vanilla goes ahead, record dropped");

        // explosions and pistons cannot launder a virtual block into its stand-in
        vault.place(low, null, false);
        List<BlockPos> blast = new ArrayList<>(List.of(new BlockPos(20, 64, 20), new BlockPos(21, 64, 20)));
        ExplosionEvent boom = (ExplosionEvent) Proxy.newProxyInstance(ExplosionEvent.class.getClassLoader(), new Class<?>[] {ExplosionEvent.class},
                (px, mm, a) -> switch (mm.getName()) {
                    case "blocks" -> blast;
                    case "dimension" -> "minecraft:overworld";
                    default -> throw new UnsupportedOperationException(mm.getName());
                });
        VirtualBlocksTest.<ExplosionEvent>listener("onBeforeExplosion").accept(boom);
        check(blast.equals(List.of(new BlockPos(21, 64, 20))), "an explosion keeps the virtual block off its list, plain blocks stay on it: " + blast);
        boolean[] cancelled = {false};
        PistonMoveEvent push = (PistonMoveEvent) Proxy.newProxyInstance(PistonMoveEvent.class.getClassLoader(), new Class<?>[] {PistonMoveEvent.class},
                (px, mm, a) -> switch (mm.getName()) {
                    case "moved" -> List.of(new BlockPos(20, 64, 20));
                    case "destroyed" -> List.<BlockPos>of();
                    case "dimension" -> "minecraft:overworld";
                    case "cancel" -> {
                        cancelled[0] = true;
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(mm.getName());
                });
        VirtualBlocksTest.<PistonMoveEvent>listener("onBeforePistonMove").accept(push);
        check(cancelled[0], "a piston that would move a virtual block is cancelled");
        cancelled[0] = false;
        WORLD.put(key(low), "minecraft:dirt");   // a stale record protects nothing
        VirtualBlocksTest.<PistonMoveEvent>listener("onBeforePistonMove").accept(push);
        check(!cancelled[0] && !vault.isAt(low), "a stale record does not stop a piston");
        vault.place(low, null, false);

        // persistence: flush on world save, a new VirtualBlocks on the same folder sees the records; a chunk that is not loaded is not judged
        vault.place(low, null, false);
        vault.place(at, null, false);
        tick(1);
        VirtualBlocksTest.<Object>listener("onWorldSaved").accept(null);
        VirtualBlocks again = mod(dir);
        VirtualBlock vault2 = again.define("demo:vault", VirtualBlockSpec.stand("minecraft:gold_block"));
        check(vault2.records().size() == 2, "records survived a restart: " + vault2.records());
        UNLOADED.add(key(at));
        check(again.recordAt(at).isPresent(), "a block in an unloaded chunk is not judged");
        UNLOADED.clear();
        WORLD.put(key(at), "minecraft:dirt");
        tick(SWEEP_TICKS);
        check(vault2.records().size() == 1, "the sweep dropped the stale record on its own");
        // a mod that no longer defines the block keeps its records untouched
        VirtualBlocksTest.<Object>listener("onServerStopping").accept(null);
        VirtualBlocks gone = mod(dir);
        gone.define("demo:other", VirtualBlockSpec.stand("minecraft:stone"));
        check(gone.records().size() == 1, "records of an undefined block are kept");
        check(LOG.stream().noneMatch(l -> l.startsWith("WARN")), "no warnings: " + LOG);
    }

    private static final int SWEEP_TICKS = 30;

    private static BlockInteractEvent interact(Location l) {
        boolean[] c = {false};
        BlockPos p = l.blockPos();
        return (BlockInteractEvent) Proxy.newProxyInstance(BlockInteractEvent.class.getClassLoader(), new Class<?>[] {BlockInteractEvent.class}, (px, m, a) ->
                switch (m.getName()) {
                    case "cancel" -> {
                        c[0] = true;
                        yield null;
                    }
                    case "isCancelled" -> c[0];
                    case "pos" -> p;
                    case "dimension" -> l.dimension();
                    case "blockId" -> "minecraft:gold_block";
                    case "hand" -> "MAIN_HAND";
                    case "player" -> player(null, false);
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static void runLater() {
        List<Runnable> run = new ArrayList<>(LATER);
        LATER.clear();
        run.forEach(Runnable::run);
    }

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
