package dev.danielstephenson.arbor.api;

import java.nio.file.Path;

/**
 * The mod's config file, {@code config/<mod id>.properties} (java.util.Properties format), read once
 * at load. If the file does not exist, the loader writes it after {@code onLoad} with every key the
 * mod asked for and its default. A value that does not parse is logged and the default is used.
 */
public interface ModConfig {
    String get(String key, String defaultValue);

    int getInt(String key, int defaultValue);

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
}
