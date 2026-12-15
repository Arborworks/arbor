package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Hologram;
import dev.danielstephenson.arbor.api.Holograms;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.Text;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Holograms: floating text from text display entities that exist only as packets. Nothing is ever added to a
 * level, so nothing is saved, no entity ticks, and a world has no trace of them. 26.3 names (javap -p):
 * <ul>
 * <li>{@code BuiltInRegistries.ENTITY_TYPE.getOptional(minecraft:text_display)}'s {@code create(Level, EntitySpawnReason)} makes a detached {@code Display$TextDisplay}
 *     that is only a data holder (never given to a level); its private setters {@code Display.setBillboardConstraints
 *     (Display$BillboardConstraints)}, {@code Display.setTransformation(com.mojang.math.Transformation)},
 *     {@code Display$TextDisplay.setText(Component)/setBackgroundColor(int)/getFlags()/setFlags(byte)} fill its
 *     {@code SynchedEntityData}; {@code getNonDefaultValues()} (a new viewer) and {@code packDirty()} (a change) give
 *     the {@code DataValue} lists. {@code TextDisplay.FLAG_SHADOW}, {@code Display$BillboardConstraints.valueOf}.</li>
 * <li>{@code ClientboundAddEntityPacket(int id, UUID, x, y, z, xRot, yRot, EntityType, int data, Vec3, double yHeadRot)},
 *     {@code ClientboundSetEntityDataPacket(int, List)}, {@code ClientboundRemoveEntitiesPacket(int...)}.</li>
 * <li>The entity id is {@code ServerLevel.getNextEntityId()}, the game's own counter shared by every real entity
 *     (it skips ids in use), so it cannot collide with one.</li>
 * </ul>
 * Viewers are worked out every few ticks (and at once for a player who joins or respawns): same dimension and within
 * {@link Holograms#SEE_BLOCKS}. A player object or level that differs from the one last sent to (respawn, dimension
 * change) is sent the hologram again, because the client forgot its entities.
 */
final class GameHolograms {
    private static final String ENTITIES = "net.minecraft.world.entity.";
    private static final String PACKETS = "net.minecraft.network.protocol.game.";
    static final int LEAVE_BLOCKS = Holograms.SEE_BLOCKS + 8;
    static final int MAX_TEXT = 1000;
    static final float MAX_SCALE = 16f;
    /** Ticks between viewer checks. */
    static final int PERIOD = 5;

    private final Supplier<Object> server;
    private final List<Holo> all = new CopyOnWriteArrayList<>();

    GameHolograms(Supplier<Object> server) {
        this.server = server;
    }

    /** The view one mod gets from {@code Server.holograms()}: its own list and cap. */
    Holograms forMod(String modId) {
        return new Holograms() {
            @Override public Hologram create(Location at, Text text) { return make(modId, at, text); }
            @Override public List<Hologram> list() {
                List<Hologram> mine = new ArrayList<>();
                for (Holo h : all) {
                    if (h.modId.equals(modId)) {
                        mine.add(h);
                    }
                }
                return mine;
            }
        };
    }

    int size() {
        return all.size();
    }

    /** The checks of the arguments of {@code create}; package-private for tests. */
    static void checkLocation(Location at) {
        if (at == null || at.dimension() == null || !Double.isFinite(at.x()) || !Double.isFinite(at.y())
                || !Double.isFinite(at.z()) || !Float.isFinite(at.yaw()) || !Float.isFinite(at.pitch())) {
            throw new IllegalArgumentException("a hologram needs a location with finite numbers and a dimension");
        }
        if (Math.abs(at.x()) > 3.0e7 || Math.abs(at.z()) > 3.0e7 || Math.abs(at.y()) > 3.0e7) {
            throw new IllegalArgumentException("a hologram location is outside the world: " + at);
        }
    }

    static void checkText(Text text) {
        if (text == null || text.plain().isEmpty()) {
            throw new IllegalArgumentException("a hologram needs text");
        }
        if (text.plain().length() > MAX_TEXT) {
            throw new IllegalArgumentException("hologram text is limited to " + MAX_TEXT + " characters");
        }
    }

    static String billboardName(String mode) {
        String m = mode == null ? "" : mode.toLowerCase(Locale.ROOT);
        return switch (m) {
            case "center", "vertical", "horizontal", "fixed" -> m.toUpperCase(Locale.ROOT);
            default -> throw new IllegalArgumentException("billboard must be center, vertical, horizontal or fixed: " + mode);
        };
    }

    static void checkScale(float scale) {
        if (!(scale > 0f) || scale > MAX_SCALE) {
            throw new IllegalArgumentException("scale must be above 0 and at most " + MAX_SCALE + ": " + scale);
        }
    }

    private Holo make(String modId, Location at, Text text) {
        checkLocation(at);
        checkText(text);
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        Object level = GameAccess.level(s, at.dimension()).orElseThrow(() ->
                new IllegalArgumentException("unknown dimension: " + at.dimension()));
        int mine = 0;
        for (Holo h : all) {
            if (h.modId.equals(modId)) {
                mine++;
            }
        }
        if (mine >= Holograms.MAX_PER_MOD) {
            throw new IllegalStateException("mod " + modId + " already has " + Holograms.MAX_PER_MOD + " holograms");
        }
        Holo h = new Holo(modId, level, at, text);
        all.add(h);
        refreshAll();
        return h;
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
        if (v == null) {
            return;
        }
        for (Holo h : all) {
            h.refresh(v);
        }
    }

    /** A player left: their connection is gone, so only forget them. */
    void playerLeft(Object serverPlayer) {
        UUID id = GameAccess.uuid(serverPlayer);
        for (Holo h : all) {
            h.viewers.remove(id);
        }
    }

    /** The server is stopping: take every hologram off every client. */
    void removeAll() {
        for (Holo h : new ArrayList<>(all)) {
            h.remove();
        }
    }

    /** A mod failed to load: whatever it made goes. */
    void removeMod(String modId) {
        for (Holo h : new ArrayList<>(all)) {
            if (h.modId.equals(modId)) {
                h.remove();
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

    /** Calls a private (or public) method by name and argument count on the object's class or a superclass. */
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

    /** {@code BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.tryParse("minecraft:text_display"))} (the type has no static constant). */
    private static Object textDisplayType(Object gameObject) throws ReflectiveOperationException {
        Object id = Reflect.call(Reflect.gameClass(gameObject, "net.minecraft.resources.Identifier"), "tryParse", "minecraft:text_display");
        Object registry = Reflect.gameClass(gameObject, "net.minecraft.core.registries.BuiltInRegistries")
                .getField("ENTITY_TYPE").get(null);
        return ((java.util.Optional<?>) Reflect.call(registry, "getOptional", id)).orElseThrow();
    }

    private static void send(Object player, Object packet) {
        GameAccess.unchecked("hologram packet", () -> {
            Object connection = player.getClass().getField("connection").get(player);
            return Reflect.call(connection, "send", packet);
        });
    }

    private record Seen(Object player, Object level) {}

    /**
     * One player as the viewer checks need them, read once per check: the reflective reads (uuid, level, dimension,
     * position) cost the same for every hologram, so a check of H holograms for P players reads each player once,
     * not H times.
     */
    private record Viewer(Object player, UUID id, Object level, String dimension, double x, double y, double z) {
        static Viewer of(Object player) {
            try {
                Object level = GameAccess.unchecked("player level", () -> Reflect.call(player, "level"));
                return GameAccess.unchecked("player position", () -> new Viewer(player, GameAccess.uuid(player), level,
                        GameAccess.dimension(level), (Double) Reflect.call(player, "getX"),
                        (Double) Reflect.call(player, "getY"), (Double) Reflect.call(player, "getZ")));
            } catch (RuntimeException e) {
                System.err.println("[arbor] hologram check failed: " + e);
                return null;
            }
        }

        double distance(Location l) {
            if (!dimension.equals(l.dimension())) {
                return Double.MAX_VALUE;
            }
            double dx = x - l.x();
            double dy = y - l.y();
            double dz = z - l.z();
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private final class Holo implements Hologram {
        final String modId;
        final int entityId;
        final UUID uuid = UUID.randomUUID();
        final Object template;
        final Map<UUID, Seen> viewers = new ConcurrentHashMap<>();
        private volatile Location at;
        private volatile Text text;
        private volatile boolean removed;

        Holo(String modId, Object level, Location at, Text text) {
            this.modId = modId;
            this.at = at;
            this.text = text;
            this.entityId = (Integer) GameAccess.unchecked("Level.getNextEntityId", () -> Reflect.call(level, "getNextEntityId"));
            this.template = GameAccess.unchecked("text display data holder", () -> {
                Object type = textDisplayType(level);
                Object reason = Reflect.gameClass(level, ENTITIES + "EntitySpawnReason").getField("COMMAND").get(null);
                Object t = Reflect.call(type, "create", level, reason);
                invoke(t, "setText", GameText.component(level, text));
                return t;
            });
        }

        private void live() {
            if (removed) {
                throw new IllegalStateException("this hologram was removed");
            }
        }

        @Override public Text text() { live(); return text; }

        @Override public Hologram setText(Text t) {
            live();
            checkText(t);
            text = t;
            change(() -> invoke(template, "setText", GameText.component(template, t)));
            return this;
        }

        @Override public Location location() { live(); return at; }

        @Override public Hologram moveTo(Location to) {
            live();
            checkLocation(to);
            Object s = server.get();
            if (s == null || GameAccess.level(s, to.dimension()).isEmpty()) {
                throw new IllegalArgumentException("unknown dimension: " + to.dimension());
            }
            at = to;
            // simplest correct move: viewers drop it and the next check shows it again at the new place
            dropViewers();
            refreshPlayers();
            return this;
        }

        @Override public Hologram billboard(String mode) {
            live();
            String name = billboardName(mode);
            change(() -> {
                Class<?> c = Reflect.gameClass(template, ENTITIES + "Display$BillboardConstraints");
                invoke(template, "setBillboardConstraints", Reflect.call(c, "valueOf", name));
            });
            return this;
        }

        @Override public Hologram background(int argb) {
            live();
            change(() -> invoke(template, "setBackgroundColor", argb));
            return this;
        }

        @Override public Hologram scale(float scale) {
            live();
            checkScale(scale);
            change(() -> {
                Class<?> vec = Reflect.gameClass(template, "org.joml.Vector3f");
                Class<?> quat = Reflect.gameClass(template, "org.joml.Quaternionf");
                Object transformation = Reflect.create(Reflect.gameClass(template, "com.mojang.math.Transformation"),
                        Reflect.create(vec, 0f, 0f, 0f), Reflect.create(quat), Reflect.create(vec, scale, scale, scale),
                        Reflect.create(quat));
                invoke(template, "setTransformation", transformation);
            });
            return this;
        }

        @Override public Hologram shadow(boolean on) {
            live();
            change(() -> {
                byte bit = (Byte) Reflect.gameClass(template, ENTITIES + "Display$TextDisplay").getField("FLAG_SHADOW").get(null);
                byte flags = (Byte) invoke(template, "getFlags");
                invoke(template, "setFlags", (byte) (on ? flags | bit : flags & ~bit));
            });
            return this;
        }

        @Override public void remove() {
            if (removed) {
                return;
            }
            removed = true;
            all.remove(this);
            for (Map.Entry<UUID, Seen> e : viewers.entrySet()) {
                sendRemove(e.getValue().player());
            }
            viewers.clear();
        }

        @Override public boolean removed() { return removed; }

        private interface Edit {
            void run() throws ReflectiveOperationException;
        }

        /** Applies the edit to the data holder and sends what changed to everyone who sees the hologram. */
        private void change(Edit edit) {
            GameAccess.unchecked("hologram data", () -> {
                edit.run();
                return null;
            });
            Object dirty = GameAccess.unchecked("hologram data", () ->
                    Reflect.call(Reflect.call(template, "getEntityData"), "packDirty"));
            if (dirty == null || viewers.isEmpty()) {
                return;
            }
            for (Seen v : viewers.values()) {
                try {
                    send(v.player(), GameAccess.unchecked("hologram data packet", () ->
                            Reflect.create(Reflect.gameClass(v.player(), PACKETS + "ClientboundSetEntityDataPacket"), entityId, dirty)));
                } catch (RuntimeException e) {
                    System.err.println("[arbor] hologram update failed for one viewer: " + e);
                }
            }
        }

        private void dropViewers() {
            for (Seen v : viewers.values()) {
                sendRemove(v.player());
            }
            viewers.clear();
        }

        private void refreshPlayers() {
            Object s = server.get();
            if (s != null) {
                for (Object p : GameAccess.players(s)) {
                    Viewer v = Viewer.of(p);
                    if (v != null) {
                        refresh(v);
                    }
                }
            }
        }

        private void sendRemove(Object player) {
            try {
                send(player, GameAccess.unchecked("remove packet", () ->
                        Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundRemoveEntitiesPacket"), (Object) new int[] {entityId})));
            } catch (RuntimeException e) {
                // the connection may be closing; nothing is left to clean up on a gone client
            }
        }

        /** Brings one player's view of this hologram up to date. */
        void refresh(Viewer v) {
            if (removed) {
                return;
            }
            try {
                Object player = v.player();
                UUID id = v.id();
                Object level = v.level();
                Location here = at;
                double d = v.distance(here);
                Seen seen = viewers.get(id);
                boolean current = seen != null && seen.player() == player && seen.level() == level;
                if (seen != null && !current) {
                    // a new player object or level: the client forgot the entity already
                    viewers.remove(id);
                    seen = null;
                }
                if (seen != null && d > LEAVE_BLOCKS) {
                    viewers.remove(id);
                    sendRemove(player);
                } else if (seen == null && d <= Holograms.SEE_BLOCKS) {
                    viewers.put(id, new Seen(player, level));
                    spawnFor(player, here);
                }
            } catch (RuntimeException e) {
                System.err.println("[arbor] hologram check failed: " + e);
            }
        }

        private void spawnFor(Object player, Location l) {
            GameAccess.unchecked("hologram spawn packets", () -> {
                Class<?> add = Reflect.gameClass(player, PACKETS + "ClientboundAddEntityPacket");
                Class<?> vec3 = Reflect.gameClass(player, "net.minecraft.world.phys.Vec3");
                Object type = textDisplayType(player);
                send(player, Reflect.create(add, entityId, uuid, l.x(), l.y(), l.z(), l.pitch(), l.yaw(), type, 0,
                        vec3.getField("ZERO").get(null), (double) l.yaw()));
                Object values = Reflect.call(Reflect.call(template, "getEntityData"), "getNonDefaultValues");
                send(player, Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundSetEntityDataPacket"), entityId, values));
                return null;
            });
        }
    }
}
