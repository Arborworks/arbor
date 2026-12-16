package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Hand;
import dev.danielstephenson.arbor.api.BlockInteractEvent;
import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.CancellableBlockEvent;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ExplosionEvent;
import dev.danielstephenson.arbor.api.PistonMoveEvent;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Scheduler;
import dev.danielstephenson.arbor.api.Server;
import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.api.VirtualBlock;
import dev.danielstephenson.arbor.api.VirtualBlockBreak;
import dev.danielstephenson.arbor.api.VirtualBlockPlace;
import dev.danielstephenson.arbor.api.VirtualBlockRecord;
import dev.danielstephenson.arbor.api.VirtualBlockSpec;
import dev.danielstephenson.arbor.api.VirtualBlockUse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * One mod's virtual blocks (design A0, phase 1b): definitions, the identity records ({@link VirtualBlockStore}) and
 * the dispatch of block place/use/break to the owning mod's handlers. Built on the public event and world API only
 * ({@code Server.blockState/setBlockState}, the cancellable block events), so it names no game class of its own.
 * Server thread only.
 */
final class VirtualBlocks {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_./-]{1,64}");
    private static final int SWEEP_PERIOD_TICKS = 10;
    private static final int SWEEP_MIN_PER_PASS = 64;
    private static final int SWEEP_MAX_PER_PASS = 512;
    private static final int FLUSH_AFTER_TICKS = 20;

    private enum Judge { VALID, STALE, UNKNOWN }

    private final String modId;
    private final Side side;
    private final ModLogger log;
    private final Events events;
    private final Scheduler scheduler;
    private final Supplier<Server> server;
    private final Function<String, ItemHandle> items;
    private final VirtualBlockStore store;
    private final Map<String, Def> defs = new LinkedHashMap<>();
    private final Map<String, Def> byItem = new LinkedHashMap<>();
    private boolean wired;
    private boolean loaded;
    private long tick;
    private long dirtySince = -1;
    private List<VirtualBlockRecord> ring = List.of();
    private int ringAt;
    private boolean ringStale = true;

    VirtualBlocks(String modId, Side side, Path dataDir, ModLogger log, Events events, Scheduler scheduler,
                  Supplier<Server> server, Function<String, ItemHandle> items) {
        this.modId = modId;
        this.side = side;
        this.log = log;
        this.events = events;
        this.scheduler = scheduler;
        this.server = server;
        this.items = items;
        this.store = new VirtualBlockStore(dataDir.resolve("blocks"), modId, log);
    }

    // ---- Content surface ----

    VirtualBlock define(String id, VirtualBlockSpec spec) {
        int colon = id == null ? -1 : id.indexOf(':');
        if (colon < 0 || !id.substring(0, colon).equals(modId) || !NAME.matcher(id.substring(colon + 1)).matches()) {
            throw new IllegalArgumentException("virtual block id must be \"" + modId + ":<name>\" (lowercase a-z 0-9 _ - . /): " + id);
        }
        if (spec == null) {
            throw new IllegalArgumentException("virtual block spec is null");
        }
        Def old = defs.get(id);
        if (old != null && old.spec.item() != null) {
            byItem.remove(old.spec.item());
        }
        Def def = new Def(id, spec);
        if (old != null) {
            def.place = old.place;
            def.use = old.use;
            def.brk = old.brk;
            def.stale = old.stale;
            def.placed = old.placed;
        }
        defs.put(id, def);
        if (spec.item() != null) {
            byItem.put(spec.item(), def);
        }
        wire();
        return def;
    }

    Optional<VirtualBlock> byId(String id) {
        return Optional.ofNullable(defs.get(id));
    }

    Optional<VirtualBlockRecord> recordAt(Location at) {
        ensureLoaded();
        VirtualBlockRecord r = lookup(at);
        if (r == null || !defs.containsKey(r.id()) || judge(r) == Judge.STALE) {
            return Optional.empty();
        }
        return Optional.of(r);
    }

    List<VirtualBlockRecord> records() {
        ensureLoaded();
        return store.all();
    }

    // ---- setup ----

    private void ensureLoaded() {
        if (loaded || side != Side.SERVER) {
            return;
        }
        loaded = true;
        int bad = store.load();
        log.info("virtual block records: " + store.size() + " read" + (bad > 0 ? ", " + bad + " bad skipped" : ""));
    }

    private void wire() {
        if (wired || side != Side.SERVER) {
            return;
        }
        wired = true;
        events.onBeforeBlockPlace(this::onBeforePlace);
        events.onBeforeBlockBreak(this::onBeforeBreak);
        events.onBeforeBlockInteract(this::onBeforeInteract);
        events.onBeforeExplosion(this::onBeforeExplosion);
        events.onBeforePistonMove(this::onBeforePiston);
        events.onTick(s -> onTick());
        events.onWorldSaved(w -> flush());
        events.onServerStopping(s -> flush());
    }

    private void flush() {
        if (loaded && store.flush()) {
            dirtySince = -1;
        }
    }

    private void onTick() {
        tick++;
        ensureLoaded();   // the first tick after start: read the records and log how many
        if (!loaded) {
            return;
        }
        if (store.isDirty()) {
            ringStale = true;
            if (dirtySince < 0) {
                dirtySince = tick;
            } else if (tick - dirtySince >= FLUSH_AFTER_TICKS) {
                flush();
                if (store.isDirty()) {
                    dirtySince = tick + 200;   // a failed write is retried in about ten seconds
                }
            }
        }
        if (tick % SWEEP_PERIOD_TICKS == 0) {
            sweep();
        }
    }

    /** Judges a few records per pass (all of them over time); records in unloaded chunks are not judged. */
    private void sweep() {
        if (ringStale) {
            ring = store.all();
            ringAt = 0;
            ringStale = false;
        }
        int perPass = Math.max(SWEEP_MIN_PER_PASS, Math.min(SWEEP_MAX_PER_PASS, ring.size() / SWEEP_PERIOD_TICKS));   // every record within ~100 ticks up to 5000 records
        for (int i = 0; i < perPass && !ring.isEmpty(); i++) {
            if (ringAt >= ring.size()) {
                ring = store.all();
                ringAt = 0;
                if (ring.isEmpty()) {
                    return;
                }
            }
            VirtualBlockRecord r = ring.get(ringAt++);
            if (store.get(r.dimension(), r.x(), r.y(), r.z()) == r && defs.containsKey(r.id())) {
                judge(r);
            }
        }
    }

    // ---- records and judging ----

    private VirtualBlockRecord lookup(Location at) {
        BlockPos p = at.blockPos();
        return store.get(at.dimension(), p.x(), p.y(), p.z());
    }

    private Judge judge(VirtualBlockRecord r) {
        Def def = defs.get(r.id());
        Optional<String> actual;
        try {
            actual = server.get().blockState(r.location());
        } catch (RuntimeException e) {
            return Judge.UNKNOWN;
        }
        if (actual.isEmpty()) {
            return Judge.UNKNOWN;   // chunk not loaded: not judged, not dropped
        }
        if (def == null || VirtualBlockStore.matches(r.state(), actual.get(), def.spec.ignoredProperties())) {
            return Judge.VALID;
        }
        store.remove(r.dimension(), r.x(), r.y(), r.z());
        log.info("virtual block record " + r.id() + " at " + r.dimension() + " " + r.x() + ", " + r.y() + ", " + r.z()
                + " dropped: the world holds " + actual.get() + " now, not " + r.state() + " (the block is left as it is)");
        if (def.stale != null) {
            def.stale.accept(r);
        }
        return Judge.STALE;
    }

    // ---- events ----

    private void onBeforePlace(CancellableBlockEvent ev) {
        Player player = ev.player();
        Def def = byItem.get(player.heldItem().arborId().orElse(""));
        if (def == null) {
            return;
        }
        String dim = ev.dimension();
        BlockPos pos = ev.pos();
        float yaw = player.location().yaw();
        scheduler.runLater(0, () -> finishPlace(def, player, dim, pos, yaw));
    }

    private void finishPlace(Def def, Player player, String dim, BlockPos pos, float yaw) {
        ensureLoaded();
        Location at = new Location(dim, pos.x() + 0.5, pos.y() + 0.5, pos.z() + 0.5, 0f, 0f);
        Server s = server.get();
        String state = s.blockState(at).orElse("");
        if (!VirtualBlockStore.blockOf(state).equals(def.spec.standInBlock())) {
            return;   // the game did not place it (refused or cancelled)
        }
        // a record that is still here for this position can only be stale (the spot was free for the placement): replace it
        store.remove(dim, pos.x(), pos.y(), pos.z());
        String fin = state;
        if (def.place != null) {
            fin = def.place.apply(new VirtualBlockPlace() {
                @Override public VirtualBlock block() { return def; }
                @Override public Player player() { return player; }
                @Override public String dimension() { return dim; }
                @Override public BlockPos pos() { return pos; }
                @Override public String state() { return state; }
                @Override public float yaw() { return yaw; }
            });
        }
        if (fin == null) {
            s.setBlockState(at, "minecraft:air", false);
            if (!player.creative() && def.spec.item() != null) {
                ItemHandle item = items.apply(def.spec.item());
                if (item != null) {
                    item.give(player, 1);
                }
            }
            return;
        }
        if (!fin.equals(state) && !s.setBlockState(at, fin, false)) {
            return;
        }
        String actual = s.blockState(at).orElse(fin);
        VirtualBlockRecord rec = new VirtualBlockRecord(def.id, dim, pos.x(), pos.y(), pos.z(), actual);
        putRecord(rec);
        if (def.placed != null) {
            def.placed.accept(rec);
        }
        log.info(player.name() + " placed " + def.id + " at " + dim + " " + pos + " (" + actual + ")");
    }

    private void onBeforeBreak(CancellableBlockEvent ev) {
        ensureLoaded();
        BlockPos p = ev.pos();
        VirtualBlockRecord r = store.get(ev.dimension(), p.x(), p.y(), p.z());
        Def def = r == null ? null : defs.get(r.id());
        if (def == null || judge(r) != Judge.VALID) {
            return;   // not ours, or a stale record (now gone): the vanilla break goes ahead
        }
        if (def.brk != null) {
            VirtualBlockRecord rec = r;
            def.brk.accept(new VirtualBlockBreak() {
                @Override public VirtualBlock block() { return def; }
                @Override public VirtualBlockRecord record() { return rec; }
                @Override public Player player() { return ev.player(); }
                @Override public BlockPos pos() { return ev.pos(); }
                @Override public String dimension() { return ev.dimension(); }
                @Override public void cancel() { ev.cancel(); }
                @Override public boolean isCancelled() { return ev.isCancelled(); }
            });
            if (ev.isCancelled()) {
                return;
            }
        }
        ev.cancel();   // Arbor removes the block itself, so the stand-in's vanilla drop never happens
        store.remove(r.dimension(), r.x(), r.y(), r.z());
        markChanged();
        server.get().setBlockState(r.location(), "minecraft:air", false);
        if (def.spec.item() != null && (!ev.player().creative() || def.spec.dropInCreative())) {
            ItemHandle item = items.apply(def.spec.item());
            if (item != null) {
                item.drop(new Location(r.dimension(), r.x() + 0.5, r.y() + 0.3, r.z() + 0.5, 0f, 0f), 1);
            }
        }
        log.info(ev.player().name() + " broke " + def.id + " at " + r.dimension() + " " + p);
    }

    private void onBeforeInteract(BlockInteractEvent ev) {
        ensureLoaded();
        BlockPos p = ev.pos();
        VirtualBlockRecord r = store.get(ev.dimension(), p.x(), p.y(), p.z());
        Def def = r == null ? null : defs.get(r.id());
        if (def == null || def.use == null || judge(r) != Judge.VALID) {
            return;
        }
        VirtualBlockRecord rec = r;
        def.use.accept(new VirtualBlockUse() {
            @Override public VirtualBlock block() { return def; }
            @Override public VirtualBlockRecord record() { return rec; }
            @Override public Player player() { return ev.player(); }
            @Override public String blockId() { return ev.blockId(); }
            @Override public BlockPos pos() { return ev.pos(); }
            @Override public String dimension() { return ev.dimension(); }
            @SuppressWarnings("removal") @Override public String hand() { return ev.hand(); }
            @Override public Hand handType() { return ev.handType(); }
            @Override public void cancel() { ev.cancel(); }
            @Override public boolean isCancelled() { return ev.isCancelled(); }
        });
    }

    /** A record of a defined block that the world still backs (a stale one is dropped by the look and protects nothing). */
    private boolean live(String dimension, BlockPos p) {
        VirtualBlockRecord r = store.get(dimension, p.x(), p.y(), p.z());
        return r != null && defs.containsKey(r.id()) && judge(r) != Judge.STALE;
    }

    /**
     * Virtual blocks are blast-proof: an explosion that would destroy the stand-in makes the game drop the stand-in's own
     * item, which would turn a virtual block into a plain, vanilla one (a dupe whenever the stand-in is worth more than the
     * mod's recipe). They are taken off the list of blocks the explosion destroys.
     */
    private void onBeforeExplosion(ExplosionEvent ev) {
        ensureLoaded();
        ev.blocks().removeIf(p -> live(ev.dimension(), p));
    }

    /** For the same reason virtual blocks are immovable (like block entities): a piston that would push, pull or crush one does not move. */
    private void onBeforePiston(PistonMoveEvent ev) {
        ensureLoaded();
        for (BlockPos p : ev.moved()) {
            if (live(ev.dimension(), p)) {
                ev.cancel();
                return;
            }
        }
        for (BlockPos p : ev.destroyed()) {
            if (live(ev.dimension(), p)) {
                ev.cancel();
                return;
            }
        }
    }

    private void putRecord(VirtualBlockRecord r) {
        store.put(r);
        markChanged();
    }

    private void markChanged() {
        ringStale = true;
        if (dirtySince < 0) {
            dirtySince = tick;
        }
    }

    // ---- the handle ----

    private final class Def implements VirtualBlock {
        final String id;
        final VirtualBlockSpec spec;
        Function<VirtualBlockPlace, String> place;
        Consumer<VirtualBlockUse> use;
        Consumer<VirtualBlockBreak> brk;
        Consumer<VirtualBlockRecord> stale;
        Consumer<VirtualBlockRecord> placed;

        Def(String id, VirtualBlockSpec spec) {
            this.id = id;
            this.spec = spec;
        }

        @Override public String id() { return id; }

        @Override public VirtualBlockSpec spec() { return spec; }

        @Override
        public boolean place(Location at, String state, boolean onlyIfReplaceable) {
            ensureLoaded();
            String st = state == null ? spec.standIn() : state;
            if (!VirtualBlockStore.blockOf(st).equals(spec.standInBlock())) {
                throw new IllegalArgumentException(id + " has the stand-in " + spec.standInBlock() + ", not " + st);
            }
            if (!server.get().setBlockState(at, st, onlyIfReplaceable)) {
                return false;
            }
            BlockPos p = at.blockPos();
            putRecord(new VirtualBlockRecord(id, at.dimension(), p.x(), p.y(), p.z(), server.get().blockState(at).orElse(st)));
            return true;
        }

        @Override
        public void adopt(Location at, String state) {
            ensureLoaded();
            String st = state == null ? spec.standIn() : state;
            if (!VirtualBlockStore.blockOf(st).equals(spec.standInBlock())) {
                throw new IllegalArgumentException(id + " has the stand-in " + spec.standInBlock() + ", not " + st);
            }
            BlockPos p = at.blockPos();
            putRecord(new VirtualBlockRecord(id, at.dimension(), p.x(), p.y(), p.z(), st));
        }

        @Override
        public boolean isAt(Location at) {
            return recordAt(at).filter(r -> r.id().equals(id)).isPresent();
        }

        @Override
        public Optional<VirtualBlockRecord> recordAt(Location at) {
            return VirtualBlocks.this.recordAt(at).filter(r -> r.id().equals(id));
        }

        @Override
        public boolean remove(Location at, boolean clearBlock) {
            ensureLoaded();
            VirtualBlockRecord r = lookup(at);
            if (r == null || !r.id().equals(id)) {
                return false;
            }
            store.remove(r.dimension(), r.x(), r.y(), r.z());
            markChanged();
            if (clearBlock) {
                Optional<String> actual = server.get().blockState(at);
                if (actual.isPresent() && VirtualBlockStore.matches(r.state(), actual.get(), spec.ignoredProperties())) {
                    server.get().setBlockState(at, "minecraft:air", false);
                }
            }
            return true;
        }

        @Override
        public List<VirtualBlockRecord> records() {
            ensureLoaded();
            List<VirtualBlockRecord> out = new ArrayList<>();
            for (VirtualBlockRecord r : store.all()) {
                if (r.id().equals(id)) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override public VirtualBlock onPlace(Function<VirtualBlockPlace, String> h) { place = h; return this; }

        @Override public VirtualBlock onPlaced(Consumer<VirtualBlockRecord> h) { placed = h; return this; }

        @Override public VirtualBlock onUse(Consumer<VirtualBlockUse> h) { use = h; return this; }

        @Override public VirtualBlock onBreak(Consumer<VirtualBlockBreak> h) { brk = h; return this; }

        @Override public VirtualBlock onStale(Consumer<VirtualBlockRecord> h) { stale = h; return this; }

        @Override public String toString() { return id; }
    }
}
