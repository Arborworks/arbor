package dev.danielstephenson.arbor.api;

import java.nio.file.Path;

/**
 * The mod's config file, {@code config/<mod id>.properties} (java.util.Properties format), read at
 * load and again on {@link #reload()}. If the file does not exist, the loader writes it after {@code onLoad} with every key the
 * mod asked for and its default. A value that does not parse is logged and the default is used.
 *
 * @since 0.1.0
 */
public interface ModConfig {
    /** The value of the key, or {@code defaultValue} when the file has none. Asking for a key also makes the loader write it (with this default) into a new config file. */
    String get(String key, String defaultValue);

    /** Like {@link #get}, parsed as an int; a value that does not parse is logged and {@code defaultValue} is used. */
    int getInt(String key, int defaultValue);

    /** Like {@link #get}, parsed as a boolean; a value that does not parse is logged and {@code defaultValue} is used. */
    boolean getBoolean(String key, boolean defaultValue);

    /**
     * Declares whose value {@code key} is (see {@link ConfigScope}); call it in {@code onLoad}, before or after the
     * first {@code get}. A key never declared is {@link ConfigScope#PERSONAL}. A shared key must be declared shared
     * on the server's copy of the mod and on the client's copy, so a server cannot change a setting the client's mod
     * did not offer to share.
     *
     * @since 0.8.0
     */
    default void declare(String key, ConfigScope scope) {
        declare(key, scope, false);
    }

    /**
     * As {@link #declare(String, ConfigScope)}; with {@code needsRestart} the value is only read at start, so the
     * server's value is not applied while joined. The generated config screen lists the difference instead.
     *
     * @since 0.8.0
     */
    default void declare(String key, ConfigScope scope, boolean needsRestart) {
        throw new UnsupportedOperationException("ModConfig.declare needs Arbor 0.8.0 or later");
    }

    /** Where the file is (or will be written). */
    Path file();

    /**
     * Reads the file again, so {@code get}, {@code getInt} and {@code getBoolean} return the new values (a
     * key removed from the file falls back to its default), then calls the callbacks of {@link #onReload}
     * and the mod's {@link ArborMod#onConfigChanged}. Also what the operator command {@code /arbor reload <mod>}
     * runs. Returns false, keeping the old values, if the file could not be read. A failing callback is logged
     * like any other mod failure and does not stop the others.
     *
     * @since 0.8.0
     */
    default boolean reload() {
        throw new UnsupportedOperationException("ModConfig.reload needs Arbor 0.8.0 or later");
    }

    /**
     * Calls {@code callback} with this config after every successful {@link #reload}, so a mod can apply new
     * values it had copied into fields.
     *
     * @since 0.8.0
     */
    default void onReload(java.util.function.Consumer<ModConfig> callback) {
        throw new UnsupportedOperationException("ModConfig.onReload needs Arbor 0.8.0 or later");
    }
}
