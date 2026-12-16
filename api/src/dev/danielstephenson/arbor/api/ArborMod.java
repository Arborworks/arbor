package dev.danielstephenson.arbor.api;

/**
 * A mod. Mods are found with {@link java.util.ServiceLoader}: list the implementing class in
 * {@code META-INF/services/dev.danielstephenson.arbor.api.ArborMod} inside the mod jar, and put
 * the jar in the server's or client's {@code mods/} folder.
 *
 * @since 0.1.0
 */
public interface ArborMod {
    /** A short, unique id, used in log lines. */
    String id();

    /** A display name for the Mods screen; defaults to {@link #id()}. */
    default String name() {
        return id();
    }

    /**
     * The mod's version for the Mods screen. Empty means unknown; the loader then falls back to the
     * {@code Implementation-Version} of the mod jar's manifest, if it has one.
     */
    default String version() {
        return "";
    }

    /** Called once, before the game starts. Register event listeners here. */
    void onLoad(ModContext context);

    /**
     * Called after the Mods screen saved this mod's config file (the screen it makes for a mod with a
     * config file and no screen of its own). {@code config} then returns the new values. Runs on the
     * client thread; a failure is logged like any other mod failure.
     */
    default void onConfigChanged(ModConfig config) {}
}
