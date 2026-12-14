package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Location;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Sounds and particles a vanilla client plays, by packets to the players' connections. 26.3 names (javap -p):
 * {@code ClientboundSoundPacket(Holder<SoundEvent>, SoundSource, double x, y, z, float volume, pitch, long seed)},
 * {@code ClientboundLevelParticlesPacket(ParticleOptions, boolean overrideLimiter, boolean alwaysShow, double x, y, z,
 * float xDist, yDist, zDist, float maxSpeed, int count)}, {@code BuiltInRegistries.SOUND_EVENT} and
 * {@code PARTICLE_TYPE} ({@code Registry.get(Identifier)} gives an Optional holder), {@code SimpleParticleType}
 * (a particle type that is its own {@code ParticleOptions}, i.e. carries no data), {@code Identifier.tryParse}.
 * Ids are checked against the game's registries, so an unknown id fails with a clear message instead of the
 * client logging an error. Nothing is written to the world or the scoreboard.
 */
final class GameEffects {
    private static final String PROTOCOL = "net.minecraft.network.protocol.game.";
    private static final String REGISTRIES = "net.minecraft.core.registries.BuiltInRegistries";
    static final double HEAR_BLOCKS = 16;
    static final double SEE_BLOCKS = 32;
    static final int MAX_PARTICLES = 1000;

    private GameEffects() {}

    /** The sound's registry holder; IllegalArgumentException (naming the id) when the game has no such sound. */
    static Object soundHolder(Object anyGame, String soundId) {
        return holder(anyGame, "SOUND_EVENT", soundId, "sound");
    }

    /** The particle's options object; IllegalArgumentException for an unknown or data-carrying particle. */
    static Object particleOptions(Object anyGame, String particleId) {
        Object holder = holder(anyGame, "PARTICLE_TYPE", particleId, "particle");
        Object type = GameAccess.unchecked("Holder.value", () -> Reflect.call(holder, "value"));
        Class<?> simple = GameAccess.unchecked("SimpleParticleType",
                () -> Reflect.gameClass(anyGame, "net.minecraft.core.particles.SimpleParticleType"));
        if (!simple.isInstance(type)) {
            throw new IllegalArgumentException("particle " + particleId + " carries extra data (colour, block, item...)"
                    + " and is not supported; use one without data such as minecraft:flame");
        }
        return type;
    }

    private static Object holder(Object anyGame, String registry, String id, String what) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("a " + what + " id is required");
        }
        return GameAccess.unchecked(what + " registry", () -> {
            Object identifier = Reflect.call(Reflect.gameClass(anyGame, "net.minecraft.resources.Identifier"), "tryParse", id);
            Object reg = Reflect.gameClass(anyGame, REGISTRIES).getField(registry).get(null);
            Optional<?> found = identifier == null ? Optional.empty() : (Optional<?>) Reflect.call(reg, "get", identifier);
            return found.orElseThrow(() -> new IllegalArgumentException("unknown " + what + " id: " + id));
        });
    }

    static void playTo(Object player, Object holder, double x, double y, double z, float volume, float pitch) {
        GameAccess.unchecked("sound packet", () -> {
            Class<?> source = Reflect.gameClass(player, "net.minecraft.sounds.SoundSource");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object master = Enum.valueOf((Class<? extends Enum>) source, "MASTER");
            send(player, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundSoundPacket"), holder, master,
                    x, y, z, volume, pitch, ThreadLocalRandom.current().nextLong()));
            return null;
        });
    }

    static void particleTo(Object player, Object options, Location at, int count, double spread, double speed) {
        GameAccess.unchecked("particle packet", () -> {
            float s = (float) spread;
            send(player, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundLevelParticlesPacket"), options,
                    false, false, at.x(), at.y(), at.z(), s, s, s, (float) speed, count));
            return null;
        });
    }

    static void checkParticleArgs(int count, double spread, double speed) {
        if (count < 1 || count > MAX_PARTICLES) {
            throw new IllegalArgumentException("particle count must be 1.." + MAX_PARTICLES + ", was " + count);
        }
        if (!(spread >= 0) || !(speed >= 0) || Double.isInfinite(spread) || Double.isInfinite(speed)) {
            throw new IllegalArgumentException("spread and speed must be finite and not negative");
        }
    }

    /** Volumes above this are lowered to it: the audible range is 16 * volume, so it cannot cover a whole dimension. */
    static final float MAX_VOLUME = 10f;

    static void checkSoundArgs(float volume, float pitch) {
        if (!(volume >= 0) || !(pitch >= 0) || Float.isInfinite(volume) || Float.isInfinite(pitch)) {
            throw new IllegalArgumentException("volume and pitch must be finite and not negative");
        }
    }

    static float clampVolume(float volume) {
        return Math.min(volume, MAX_VOLUME);
    }

    /** Players in the location's dimension within {@code range} blocks. */
    static List<Object> near(Object server, Location at, double range) {
        List<Object> out = new ArrayList<>();
        for (Object p : GameAccess.players(server)) {
            Location l = GameAccess.location(p);
            if (l.dimension().equals(at.dimension())) {
                double dx = l.x() - at.x(), dy = l.y() - at.y(), dz = l.z() - at.z();
                if (dx * dx + dy * dy + dz * dz <= range * range) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    static void send(Object player, Object packet) throws ReflectiveOperationException {
        Reflect.call(player.getClass().getField("connection").get(player), "send", packet);
    }
}
