package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Effects;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.Player;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Sounds and particles as single packets. 26.3 names (javap -p on the server jar):
 * <ul>
 * <li>{@code ClientboundSoundPacket(Holder<SoundEvent>, SoundSource, double x, y, z, float volume, float pitch, long seed)};
 *     the holder is {@code BuiltInRegistries.SOUND_EVENT.get(Identifier)} when the id is registered, otherwise
 *     {@code Holder.direct(SoundEvent.createVariableRangeEvent(Identifier))}, which the client resolves in its resource
 *     packs. {@code SoundSource} constants are the mixer channels.</li>
 * <li>{@code ClientboundLevelParticlesPacket(ParticleOptions, boolean overrideLimiter, boolean alwaysShow, x, y, z,
 *     float xDist, yDist, zDist, float maxSpeed, int count)}; the options are the {@code SimpleParticleType} from
 *     {@code BuiltInRegistries.PARTICLE_TYPE.getOptional(Identifier)} (other particle types need options and are refused).</li>
 * <li>{@code Identifier.tryParse}, {@code Registry.get/getOptional(Identifier)}, {@code ServerPlayer.connection.send}.</li>
 * </ul>
 */
final class GameEffects implements Effects {
    private static final String PACKETS = "net.minecraft.network.protocol.game.";
    private static final String REGISTRIES = "net.minecraft.core.registries.BuiltInRegistries";
    static final float MAX_VOLUME = 100f;
    static final double MAX_SPREAD = 32;
    static final double MAX_SPEED = 10;

    private final Supplier<Object> server;

    GameEffects(Supplier<Object> server) {
        this.server = server;
    }

    // --- argument checks (package-private for tests) -------------------------------------------------------------

    static void checkLocation(Location at) {
        if (at == null || at.dimension() == null || !Double.isFinite(at.x()) || !Double.isFinite(at.y())
                || !Double.isFinite(at.z()) || Math.abs(at.x()) > 3.0e7 || Math.abs(at.y()) > 3.0e7
                || Math.abs(at.z()) > 3.0e7) {
            throw new IllegalArgumentException("an effect needs a location with finite numbers inside the world and a dimension: " + at);
        }
    }

    static String checkId(String id, String what) {
        if (id == null || !id.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
            throw new IllegalArgumentException(what + " must look like namespace:path (lower case): " + id);
        }
        return id.contains(":") ? id : "minecraft:" + id;
    }

    static void checkSound(String soundId, Channel channel, float volume, float pitch) {
        checkId(soundId, "a sound id");
        if (channel == null) {
            throw new IllegalArgumentException("a sound needs a channel");
        }
        if (!(volume >= 0f) || volume > MAX_VOLUME) {
            throw new IllegalArgumentException("volume must be 0 to " + MAX_VOLUME + ": " + volume);
        }
        if (!(pitch >= 0.5f) || pitch > 2f) {
            throw new IllegalArgumentException("pitch must be 0.5 to 2: " + pitch);
        }
    }

    static void checkParticles(String particleId, int count, double sx, double sy, double sz, double speed) {
        checkId(particleId, "a particle id");
        if (count < 1 || count > MAX_PARTICLES) {
            throw new IllegalArgumentException("count must be 1 to " + MAX_PARTICLES + ": " + count);
        }
        for (double spread : new double[] {sx, sy, sz}) {
            if (!(spread >= 0) || spread > MAX_SPREAD) {
                throw new IllegalArgumentException("spread must be 0 to " + MAX_SPREAD + ": " + spread);
            }
        }
        if (!(speed >= 0) || speed > MAX_SPEED) {
            throw new IllegalArgumentException("speed must be 0 to " + MAX_SPEED + ": " + speed);
        }
    }

    // --- Effects -----------------------------------------------------------------------------------------------

    @Override public int playSound(Location at, String soundId, Channel channel, float volume, float pitch) {
        checkLocation(at);
        checkSound(soundId, channel, volume, pitch);
        Object s = started();
        Object level = GameAccess.level(s, at.dimension()).orElseThrow(() ->
                new IllegalArgumentException("unknown dimension: " + at.dimension()));
        double range = 16.0 * Math.max(volume, 1f);
        int sent = 0;
        for (Object p : GameAccess.players(s)) {
            if (near(p, level, at, range)) {
                sendSound(p, at, soundId, channel, volume, pitch);
                sent++;
            }
        }
        return sent;
    }

    @Override public void playSound(Player to, Location at, String soundId, Channel channel, float volume, float pitch) {
        checkLocation(at);
        checkSound(soundId, channel, volume, pitch);
        started();
        sendSound(handle(to), at, soundId, channel, volume, pitch);
    }

    @Override public int spawnParticles(Location at, String particleId, int count, double sx, double sy, double sz,
            double speed) {
        checkLocation(at);
        checkParticles(particleId, count, sx, sy, sz, speed);
        Object s = started();
        Object level = GameAccess.level(s, at.dimension()).orElseThrow(() ->
                new IllegalArgumentException("unknown dimension: " + at.dimension()));
        Object packet = particlePacket(level, at, particleId, count, sx, sy, sz, speed);
        int sent = 0;
        for (Object p : GameAccess.players(s)) {
            if (near(p, level, at, PARTICLE_BLOCKS)) {
                send(p, packet);
                sent++;
            }
        }
        return sent;
    }

    @Override public void spawnParticles(Player to, Location at, String particleId, int count, double sx, double sy,
            double sz, double speed) {
        checkLocation(at);
        checkParticles(particleId, count, sx, sy, sz, speed);
        started();
        Object p = handle(to);
        send(p, particlePacket(p, at, particleId, count, sx, sy, sz, speed));
    }

    // --- game access -------------------------------------------------------------------------------------------

    private Object started() {
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        return s;
    }

    private static Object handle(Player to) {
        if (to == null) {
            throw new IllegalArgumentException("a player is needed");
        }
        return to.handle();
    }

    private static boolean near(Object player, Object level, Location at, double range) {
        Location l = GameAccess.location(player);
        if (!l.dimension().equals(at.dimension())) {
            return false;
        }
        double dx = l.x() - at.x();
        double dy = l.y() - at.y();
        double dz = l.z() - at.z();
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    private static Object identifier(Object any, String id) throws ReflectiveOperationException {
        Object parsed = Reflect.call(Reflect.gameClass(any, "net.minecraft.resources.Identifier"), "tryParse", id);
        if (parsed == null) {
            throw new IllegalArgumentException("not a valid identifier: " + id);
        }
        return parsed;
    }

    private static Object registry(Object any, String field) throws ReflectiveOperationException {
        return Reflect.gameClass(any, REGISTRIES).getField(field).get(null);
    }

    private static void sendSound(Object player, Location at, String soundId, Channel channel, float volume, float pitch) {
        Object packet = GameAccess.unchecked("sound packet", () -> {
            Object id = identifier(player, checkId(soundId, "a sound id"));
            Object found = ((java.util.Optional<?>) Reflect.call(registry(player, "SOUND_EVENT"), "get", id)).orElse(null);
            Object holder = found;
            if (holder == null) {
                // not in the registry: the client looks the id up in its resource packs (custom sounds)
                Object event = Reflect.call(Reflect.gameClass(player, "net.minecraft.sounds.SoundEvent"),
                        "createVariableRangeEvent", id);
                holder = Reflect.call(Reflect.gameClass(player, "net.minecraft.core.Holder"), "direct", event);
            }
            Object source = Reflect.gameClass(player, "net.minecraft.sounds.SoundSource")
                    .getField(channel.name()).get(null);
            return Reflect.create(Reflect.gameClass(player, PACKETS + "ClientboundSoundPacket"), holder, source,
                    at.x(), at.y(), at.z(), volume, pitch, ThreadLocalRandom.current().nextLong());
        });
        send(player, packet);
    }

    private static Object particlePacket(Object any, Location at, String particleId, int count, double sx, double sy,
            double sz, double speed) {
        try {
            return buildParticles(any, at, particleId, count, sx, sy, sz, speed);
        } catch (IllegalStateException e) {
            // GameAccess.unchecked wraps every RuntimeException; a refusal of the input is passed on as it was
            if (e.getCause() instanceof IllegalArgumentException refused) {
                throw refused;
            }
            throw e;
        }
    }

    private static Object buildParticles(Object any, Location at, String particleId, int count, double sx, double sy,
            double sz, double speed) {
        return GameAccess.unchecked("particle packet", () -> {
            Object id = identifier(any, checkId(particleId, "a particle id"));
            Object type = ((java.util.Optional<?>) Reflect.call(registry(any, "PARTICLE_TYPE"), "getOptional", id))
                    .orElseThrow(() -> new IllegalArgumentException("unknown particle: " + particleId));
            Class<?> simple = Reflect.gameClass(any, "net.minecraft.core.particles.SimpleParticleType");
            if (!simple.isInstance(type)) {
                throw new IllegalArgumentException("particle " + particleId + " needs options and is not supported; use one without (flame, happy_villager, ...)");
            }
            return Reflect.create(Reflect.gameClass(any, PACKETS + "ClientboundLevelParticlesPacket"), type, false,
                    false, at.x(), at.y(), at.z(), (float) sx, (float) sy, (float) sz, (float) speed, count);
        });
    }

    private static void send(Object player, Object packet) {
        GameAccess.unchecked("effect packet", () -> {
            Object connection = player.getClass().getField("connection").get(player);
            return Reflect.call(connection, "send", packet);
        });
    }
}
