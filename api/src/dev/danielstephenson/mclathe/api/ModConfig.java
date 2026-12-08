package dev.danielstephenson.mclathe.api;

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

    /** Where the file is (or will be written). */
    Path file();
}
