package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.Model;
import dev.danielstephenson.arbor.api.ModelPart;
import dev.danielstephenson.arbor.api.ModelSpec;
import dev.danielstephenson.arbor.api.Models;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Display models: groups of block and item display entities that exist only as packets (the same idea as
 * {@link GameHolograms}: nothing is added to a level, so nothing is saved). 26.3 names (javap -p):
 * <ul>
 * <li>{@code BuiltInRegistries.ENTITY_TYPE.getOptional(minecraft:block_display / item_display)}'s
 *     {@code create(Level, EntitySpawnReason)} makes a detached {@code Display$BlockDisplay} / {@code Display$ItemDisplay}
 *     that is only a data holder; its private setters {@code BlockDisplay.setBlockState(BlockState)},
 *     {@code ItemDisplay.setItemStack(ItemStack)}, {@code ItemDisplay.setItemTransform(ItemDisplayContext)},
 *     {@code Display.setTransformation(com.mojang.math.Transformation)},
 *     {@code Display.setTransformationInterpolationDuration(int)}, {@code Display.setPosRotInterpolationDuration(int)} fill its
 *     {@code SynchedEntityData}; {@code getNonDefaultValues()} (a new viewer) and {@code packDirty()} (a change) give
 *     the {@code DataValue} lists. The private {@code Display.DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID}
 *     accessor with {@code DataValue.create(accessor, 0)} restarts the client's interpolation on every change.</li>
 * <li>{@code BlockStateParser.parseForBlock(Registry, String, boolean).blockState()}, {@code ItemDisplayContext} constants.</li>
 * <li>{@code ClientboundAddEntityPacket}, {@code ClientboundSetEntityDataPacket}, {@code ClientboundRemoveEntitiesPacket},
 *     {@code ClientboundTeleportEntityPacket(int, PositionMoveRotation, Set<Relative>, boolean)},
 *     {@code PositionMoveRotation(Vec3, Vec3, float, float)}.</li>
 * </ul>
 * Every part entity sits at the model's origin; its offset, scale and turn are in its transformation, so turning the
 * model or a part is a data change the client interpolates, and moving the model is a teleport the client interpolates.
 * Viewers are worked out every few ticks (and at once for a player who joins or respawns), as for holograms.
 */
final class GameModels {
    private static final String ENTITIES = "net.minecraft.world.entity.";
    private static final String PACKETS = "net.minecraft.network.protocol.game.";
    static final int LEAVE_BLOCKS = Models.SEE_BLOCKS + 8;
    static final int MAX_INTERPOLATION = 1200;
    /** Ticks between viewer checks. */
    static final int PERIOD = 5;

    private final Supplier<Object> server;
    private final List<Mdl> all = new CopyOnWriteArrayList<>();

    GameModels(Supplier<Object> server) {
        this.server = server;
    }

    /** The view one mod gets from {@code Server.models()}: its own list and cap. */
    Models forMod(String modId) {
        return new Models() {
            @Override public Model create(Location at, ModelSpec spec) { return make(modId, at, spec); }
            @Override public List<Model> list() {
                List<Model> mine = new ArrayList<>();
                for (Mdl m : all) {
                    if (m.modId.equals(modId)) {
                        mine.add(m);
                    }
                }
                return mine;
            }
        };
    }

    int size() {
        return all.size();
    }

    static void checkSpec(ModelSpec spec) {
        if (spec == null || spec.parts().isEmpty()) {
            throw new IllegalArgumentException("a model needs a spec with at least one part");
        }
    }

    static void checkInterpolation(int ticks) {
        if (ticks < 0 || ticks > MAX_INTERPOLATION) {
            throw new IllegalArgumentException("interpolation must be 0 to " + MAX_INTERPOLATION + " ticks: " + ticks);
        }
    }

    private Mdl make(String modId, Location at, ModelSpec spec) {
        GameHolograms.checkLocation(at);
        checkSpec(spec);
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        Object level = GameAccess.level(s, at.dimension()).orElseThrow(() ->
                new IllegalArgumentException("unknown dimension: " + at.dimension()));
        int mine = 0;
        for (Mdl m : all) {
            if (m.modId.equals(modId)) {
                mine++;
            }
        }
        if (mine >= Models.MAX_PER_MOD) {
            throw new IllegalStateException("mod " + modId + " already has " + Models.MAX_PER_MOD + " models");
        }
        Mdl m = new Mdl(modId, level, at);
        for (Map.Entry<String, ModelPart> e : spec.parts().entrySet()) {
            m.parts.put(e.getKey(), m.newPart(e.getValue()));   // throws before anything is shown
        }
        all.add(m);
        refreshAll();
        return m;
    }

    /** Every few ticks: who sees what. */
    void tick(long ticks) {
        if (!all.isEmpty() && ticks % PERIOD == 0) {
            refreshAll();
        }
    }

    /** A player joined or respawned (a new object): send them what is in range at once. */
    void refreshPlayer(Object serverPlayer) {
        if (all.isEmpty()) {
            return;
        }
        Viewer v = Viewer.of(serverPlayer);
        for (Mdl m : all) {
            m.refresh(v);
        }
    }

    /** A player left: their connection is gone, so only forget them. */
    void playerLeft(Object serverPlayer) {
        UUID id = GameAccess.uuid(serverPlayer);
        for (Mdl m : all) {
            m.viewers.remove(id);
        }
    }

    /** The server is stopping: take every model off every client. */
    void removeAll() {
        for (Mdl m : new ArrayList<>(all)) {
            m.remove();
        }
    }

    /** A mod failed to load: whatever it made goes. */
    void removeMod(String modId) {
        for (Mdl m : new ArrayList<>(all)) {
            if (m.modId.equals(modId)) {
                m.remove();
            }
        }
    }

    private void refreshAll() {
        Object s = server.get();
        if (s == null) {
            return;
        }
        for (Object p : GameAccess.players(s)) {
            refreshPlayer(p);
        }
    }

    // --- reflection helpers -------------------------------------------------------------------------------------

    private static Object invoke(Object target, String name, Object... args) throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    try {
                        return m.invoke(target, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        if (e.getCause() instanceof RuntimeException r) {
                            throw r;
                        }
                        throw e;
                    }
                }
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }

    private static Object entityType(Object gameObject, String id) throws ReflectiveOperationException {
        Object key = Reflect.call(Reflect.gameClass(gameObject, "net.minecraft.resources.Identifier"), "tryParse", id);
        Object registry = Reflect.gameClass(gameObject, "net.minecraft.core.registries.BuiltInRegistries")
                .getField("ENTITY_TYPE").get(null);
        return ((Optional<?>) Reflect.call(registry, "getOptional", key)).orElseThrow();
    }

    private static void send(Object player, Object packet) {
        GameAccess.unchecked("model packet", () -> {
            Object connection = player.getClass().getField("connection").get(player);
            return Reflect.call(connection, "send", packet);
        });
    }

    /** One read of a player: object, level and position. */
    private record Viewer(Object player, UUID id, Object level, String dimension, double x, double y, double z) {
        static Viewer of(Object player) {
            return GameAccess.unchecked("player position", () -> {
                Object level = Reflect.call(player, "level");
                return new Viewer(player, GameAccess.uuid(player), level, GameAccess.dimension(level),
                        (Double) Reflect.call(player, "getX"), (Double) Reflect.call(player, "getY"),
                        (Double) Reflect.call(player, "getZ"));
            });
        }
    }

    private record Seen(Object player, Object level) {}

    /** One part entity: its id, the data holder, and the part it shows. */
    private static final class Piece {
        final int entityId;
        final UUID uuid = UUID.randomUUID();
        final Object template;
        final String type;
        ModelPart part;

        Piece(int entityId, Object template, String type, ModelPart part) {
            this.entityId = entityId;
            this.template = template;
            this.type = type;
            this.part = part;
        }
    }

    private final class Mdl implements Model {
        final String modId;
        final Object level;
        final Map<String, Piece> parts = new LinkedHashMap<>();
        final Map<UUID, Seen> viewers = new ConcurrentHashMap<>();
        private volatile Location at;
        private volatile int interpolation;
        private volatile boolean removed;

        Mdl(String modId, Object level, Location at) {
            this.modId = modId;
            this.level = level;
            this.at = at;
        }

        private void live() {
            if (removed) {
                throw new IllegalStateException("this model was removed");
            }
        }

        /** A new part entity whose data holder is filled; nothing is sent. */
        Piece newPart(ModelPart part) {
            String type = part.kind() == ModelPart.Kind.BLOCK ? "minecraft:block_display" : "minecraft:item_display";
            int id = (Integer) GameAccess.unchecked("Level.getNextEntityId", () -> Reflect.call(level, "getNextEntityId"));
            Object template = GameAccess.unchecked("display data holder", () -> {
                Object reason = Reflect.gameClass(level, ENTITIES + "EntitySpawnReason").getField("COMMAND").get(null);
                return Reflect.call(entityType(level, type), "create", level, reason);
            });
            Piece piece = new Piece(id, template, type, part);
            try {
                GameAccess.unchecked("display data", () -> {
                    fill(piece, part);
                    invoke(template, "setTransformationInterpolationDuration", interpolation);
                    invoke(template, "setPosRotInterpolationDuration", interpolation);
                    return null;
                });
            } catch (IllegalStateException e) {
                throw badInput(e);
            }
            return piece;
        }

        /** Puts the part's content and its transformation into the data holder. */
        private void fill(Piece piece, ModelPart part) throws ReflectiveOperationException {
            Object t = piece.template;
            if (part.kind() == ModelPart.Kind.BLOCK) {
                Object registry = Reflect.gameClass(t, "net.minecraft.core.registries.BuiltInRegistries").getField("BLOCK").get(null);
                Object state;
                try {
                    Object parsed = Reflect.call(Reflect.gameClass(t, "net.minecraft.commands.arguments.blocks.BlockStateParser"),
                            "parseForBlock", registry, part.id(), false);
                    state = Reflect.call(parsed, "blockState");
                } catch (ReflectiveOperationException | RuntimeException e) {
                    throw new IllegalArgumentException("the game does not know the block state " + part.id());
                }
                invoke(t, "setBlockState", state);
            } else {
                Object stack;
                if (part.handle() != null) {
                    stack = ItemAccess.stack(t, part.handle().spec(), part.handle().id(), 1);
                } else {
                    Object registry = Reflect.gameClass(t, "net.minecraft.core.registries.BuiltInRegistries").getField("ITEM").get(null);
                    Object key = Reflect.call(Reflect.gameClass(t, "net.minecraft.resources.Identifier"), "tryParse", part.id());
                    if (key == null || !(Boolean) Reflect.call(registry, "containsKey", key)) {
                        throw new IllegalArgumentException("the game does not know the item " + part.id());
                    }
                    stack = ItemAccess.vanillaStack(t, part.id(), 1);
                }
                invoke(t, "setItemStack", stack);
                Object ctx = Reflect.gameClass(t, "net.minecraft.world.item.ItemDisplayContext")
                        .getField(part.context().toUpperCase(java.util.Locale.ROOT)).get(null);
                invoke(t, "setItemTransform", ctx);
            }
            float[] m = ModelMath.transform(at.yaw(), part);
            Class<?> vec = Reflect.gameClass(t, "org.joml.Vector3f");
            Class<?> quat = Reflect.gameClass(t, "org.joml.Quaternionf");
            invoke(t, "setTransformation", Reflect.create(Reflect.gameClass(t, "com.mojang.math.Transformation"),
                    Reflect.create(vec, m[0], m[1], m[2]), Reflect.create(quat, m[3], m[4], m[5], m[6]),
                    Reflect.create(vec, m[7], m[8], m[9]), Reflect.create(quat)));
        }

        @Override public Location location() { live(); return at; }

        @Override public Model moveTo(Location to) {
            live();
            GameHolograms.checkLocation(to);
            Object s = server.get();
            if (s == null || GameAccess.level(s, to.dimension()).isEmpty()) {
                throw new IllegalArgumentException("unknown dimension: " + to.dimension());
            }
            if (!to.dimension().equals(at.dimension())) {
                // a model lives in one level; another dimension is a fresh model there
                throw new IllegalArgumentException("a model cannot change dimension; remove it and create it in " + to.dimension());
            }
            boolean turned = to.yaw() != at.yaw();
            Location old = at;
            at = new Location(to.dimension(), to.x(), to.y(), to.z(), to.yaw(), 0f);
            if (turned) {
                retransformAll();
            }
            if (old.x() != to.x() || old.y() != to.y() || old.z() != to.z()) {
                for (Seen v : viewers.values()) {
                    for (Piece p : parts.values()) {
                        sendQuietly(v.player(), () -> teleportPacket(v.player(), p));
                    }
                }
            }
            return this;
        }

        @Override public Model rotate(float yaw) {
            live();
            if (!Float.isFinite(yaw)) {
                throw new IllegalArgumentException("yaw must be a finite number");
            }
            at = new Location(at.dimension(), at.x(), at.y(), at.z(), yaw, 0f);
            retransformAll();
            return this;
        }

        @Override public Model interpolation(int ticks) {
            live();
            checkInterpolation(ticks);
            interpolation = ticks;
            for (Piece p : parts.values()) {
                change(p, () -> {
                    invoke(p.template, "setTransformationInterpolationDuration", ticks);
                    invoke(p.template, "setPosRotInterpolationDuration", ticks);
                }, false);
            }
            return this;
        }

        private void retransformAll() {
            for (Piece p : parts.values()) {
                change(p, () -> fill(p, p.part), true);
            }
        }

        @Override public Model setPart(String name, ModelPart part) {
            live();
            if (!ModelSpec.validName(name) || part == null) {
                throw new IllegalArgumentException("a part needs a name of 1-32 characters of a-z 0-9 _ - and a part");
            }
            Piece old = parts.get(name);
            if (old == null && parts.size() >= ModelSpec.MAX_PARTS) {
                throw new IllegalStateException("a model has at most " + ModelSpec.MAX_PARTS + " parts");
            }
            if (old != null && old.part.kind() == part.kind()) {
                change(old, () -> fill(old, part), true);
                old.part = part;
                return this;
            }
            Piece fresh = newPart(part);   // may throw: then nothing has changed
            if (old != null) {
                for (Seen v : viewers.values()) {
                    sendRemove(v.player(), old);
                }
            }
            parts.put(name, fresh);
            for (Seen v : viewers.values()) {
                spawnPiece(v.player(), fresh);
            }
            return this;
        }

        @Override public Model removePart(String name) {
            live();
            Piece old = parts.remove(name);
            if (old != null) {
                for (Seen v : viewers.values()) {
                    sendRemove(v.player(), old);
                }
            }
            return this;
        }

        @Override public Optional<ModelPart> part(String name) {
            live();
            Piece p = parts.get(name);
            return p == null ? Optional.empty() : Optional.of(p.part);
        }

        @Override public List<String> partNames() { live(); return new ArrayList<>(parts.keySet()); }

        @Override public void remove() {
            if (removed) {
                return;
            }
            removed = true;
            all.remove(this);
            for (Seen v : viewers.values()) {
                for (Piece p : parts.values()) {
                    sendRemove(v.player(), p);
                }
            }
            viewers.clear();
        }

        @Override public boolean removed() { return removed; }

        /** A block or item the game does not know is the caller's mistake, not a missing game feature. */
        private RuntimeException badInput(IllegalStateException e) {
            return e.getCause() instanceof IllegalArgumentException iae ? iae : e;
        }

        private interface Edit {
            void run() throws ReflectiveOperationException;
        }

        /**
         * Applies the edit to the part's data holder and sends what changed to every viewer; when the model glides
         * ({@code restart}) the client's interpolation start is sent too, so the same change twice in a row still animates.
         */
        private void change(Piece p, Edit edit, boolean restart) {
            try {
                GameAccess.unchecked("model data", () -> {
                    edit.run();
                    return null;
                });
            } catch (IllegalStateException e) {
                throw badInput(e);
            }
            if (viewers.isEmpty()) {
                GameAccess.unchecked("model data", () -> Reflect.call(Reflect.call(p.template, "getEntityData"), "packDirty"));
                return;
            }
            List<Object> values = new ArrayList<>();
            Object dirty = GameAccess.unchecked("model data", () -> Reflect.call(Reflect.call(p.template, "getEntityData"), "packDirty"));
            if (dirty != null) {
                values.addAll((List<?>) dirty);
            }
            if (restart && interpolation > 0) {
                values.add(GameAccess.unchecked("interpolation start", () -> startValue(p.template)));
            }
            if (values.isEmpty()) {
                return;
            }
            for (Seen v : viewers.values()) {
                sendQuietly(v.player(), () -> Reflect.create(Reflect.gameClass(v.player(), PACKETS + "ClientboundSetEntityDataPacket"),
                        p.entityId, values));
            }
        }

        /** {@code DataValue.create(Display.DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID, 0)}. */
        private Object startValue(Object template) throws ReflectiveOperationException {
            java.lang.reflect.Field f = Reflect.gameClass(template, ENTITIES + "Display")
                    .getDeclaredField("DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID");
            f.setAccessible(true);
            return Reflect.call(Reflect.gameClass(template, "net.minecraft.network.syncher.SynchedEntityData$DataValue"),
                    "create", f.get(null), 0);
        }

        private void sendQuietly(Object player, java.util.concurrent.Callable<Object> packet) {
            try {
                send(player, packet.call());
            } catch (Exception e) {
                System.err.println("[arbor] model update failed for one viewer: " + e);
            }
        }

        private void sendRemove(Object player, Piece p) {
            try {
                send(player, GameAccess.unchecked("remove packet", () ->
                        Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundRemoveEntitiesPacket"), (Object) new int[] {p.entityId})));
            } catch (RuntimeException e) {
                // the connection may be closing; nothing is left to clean up on a gone client
            }
        }

        /** Brings one player's view of this model up to date. */
        void refresh(Viewer v) {
            if (removed) {
                return;
            }
            try {
                Location here = at;
                double d = v.dimension().equals(here.dimension())
                        ? Math.sqrt(sq(v.x() - here.x()) + sq(v.y() - here.y()) + sq(v.z() - here.z())) : Double.MAX_VALUE;
                Seen seen = viewers.get(v.id());
                boolean current = seen != null && seen.player() == v.player() && seen.level() == v.level();
                if (seen != null && !current) {
                    viewers.remove(v.id());   // a new player object or level: the client forgot the entities already
                    seen = null;
                }
                if (seen != null && d > LEAVE_BLOCKS) {
                    viewers.remove(v.id());
                    for (Piece p : parts.values()) {
                        sendRemove(v.player(), p);
                    }
                } else if (seen == null && d <= Models.SEE_BLOCKS) {
                    viewers.put(v.id(), new Seen(v.player(), v.level()));
                    for (Piece p : parts.values()) {
                        spawnPiece(v.player(), p);
                    }
                }
            } catch (RuntimeException e) {
                System.err.println("[arbor] model check failed: " + e);
            }
        }

        private double sq(double d) {
            return d * d;
        }

        private Object teleportPacket(Object player, Piece p) throws ReflectiveOperationException {
            Class<?> vec3 = Reflect.gameClass(player, "net.minecraft.world.phys.Vec3");
            Location l = at;
            Object pos = Reflect.create(vec3, l.x(), l.y(), l.z());
            Object move = Reflect.create(Reflect.gameClass(player, ENTITIES + "PositionMoveRotation"), pos,
                    vec3.getField("ZERO").get(null), 0f, 0f);
            return Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundTeleportEntityPacket"), p.entityId, move,
                    java.util.Set.of(), false);
        }

        private void spawnPiece(Object player, Piece p) {
            GameAccess.unchecked("model spawn packets", () -> {
                Class<?> add = Reflect.gameClass(player, PACKETS + "ClientboundAddEntityPacket");
                Class<?> vec3 = Reflect.gameClass(player, "net.minecraft.world.phys.Vec3");
                Location l = at;
                send(player, Reflect.create(add, p.entityId, p.uuid, l.x(), l.y(), l.z(), 0f, 0f, entityType(player, p.type), 0,
                        vec3.getField("ZERO").get(null), 0.0));
                Object values = Reflect.call(Reflect.call(p.template, "getEntityData"), "getNonDefaultValues");
                send(player, Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundSetEntityDataPacket"), p.entityId, values));
                return null;
            });
        }
    }
}
