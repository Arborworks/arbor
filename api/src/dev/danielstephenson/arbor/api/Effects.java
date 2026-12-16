package dev.danielstephenson.arbor.api;

/**
 * Sounds and particles that vanilla clients play and draw, sent as single packets (see {@code Server.effects()}).
 * Nothing is added to the world: a sound or a puff of particles is gone once it has played. Players in the dimension
 * of the location hear a sound within {@code 16 * max(volume, 1)} blocks (the game's own range) and see particles
 * within {@link #PARTICLE_BLOCKS} blocks. The overloads taking a {@link Player} send to that one player only (a
 * private cue), wherever {@code at} is. Call every method on the server thread.
 *
 * <p>A sound id is a registered sound event such as {@code minecraft:entity.experience_orb.pickup}, or any other
 * {@code namespace:path}: the client plays it if one of its resource packs defines it (a server resource pack makes
 * custom sounds that way) and plays nothing otherwise. A particle id is a registered particle without options, such
 * as {@code minecraft:flame} or {@code minecraft:happy_villager}; particles that need options (dust, block,
 * item...) are refused.
 *
 * @since 0.8.0
 */
public interface Effects {
    /** Particles are sent to players within this many blocks of the spot. */
    int PARTICLE_BLOCKS = 32;

    /** The most particles one call may ask for. */
    int MAX_PARTICLES = 500;

    /** The mixer channel a sound is played on (the client's volume sliders). */
    enum Channel { MASTER, MUSIC, RECORDS, WEATHER, BLOCKS, HOSTILE, NEUTRAL, PLAYERS, AMBIENT, VOICE, UI }

    /**
     * Plays a sound at {@code at} for the players near it. Volume is 0 to 100 (above 1 only makes it carry further),
     * pitch 0.5 to 2. Throws IllegalArgumentException for a null or bad id, a location that is not finite, an unknown
     * dimension, or a volume or pitch outside its range; IllegalStateException before the server has started.
     *
     * @return how many players were sent it
     */
    int playSound(Location at, String soundId, Channel channel, float volume, float pitch);

    /** {@link #playSound(Location, String, Channel, float, float)} on the {@link Channel#MASTER} channel. */
    default int playSound(Location at, String soundId, float volume, float pitch) {
        return playSound(at, soundId, Channel.MASTER, volume, pitch);
    }

    /** Plays a sound to one player only, as if it came from {@code at}. */
    void playSound(Player to, Location at, String soundId, Channel channel, float volume, float pitch);

    /** Plays a sound to one player only, at the player's own position. */
    default void playSound(Player to, String soundId, float volume, float pitch) {
        playSound(to, to.location(), soundId, Channel.MASTER, volume, pitch);
    }

    /**
     * Spawns {@code count} (1 to {@link #MAX_PARTICLES}) particles around {@code at}, each placed randomly within
     * {@code spread} blocks on the three axes (0 to 32) and moving with a speed of 0 to 10. Same refusals as
     * {@link #playSound}, plus an unknown particle or one that needs options.
     *
     * @return how many players were sent them
     */
    int spawnParticles(Location at, String particleId, int count, double spreadX, double spreadY, double spreadZ,
            double speed);

    /** Spawns particles for one player only (that player's dimension need not be {@code at}'s). */
    void spawnParticles(Player to, Location at, String particleId, int count, double spreadX, double spreadY,
            double spreadZ, double speed);
}
