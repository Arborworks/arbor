package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.ModConfig;
import dev.danielstephenson.mclathe.api.ModLogger;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/** {@code config/<mod id>.properties}, read once at load; see {@link ModConfig}. */
final class PropertiesConfig implements ModConfig {
    private final Path file;
    private final ModLogger log;
    private final Properties values = new Properties();
    private final Map<String, String> defaults = new TreeMap<>();
    private final boolean existed;

    PropertiesConfig(Path file, ModLogger log) {
        this.file = file;
        this.log = log;
        this.existed = Files.isRegularFile(file);
        if (existed) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values.load(r);
            } catch (IOException | IllegalArgumentException e) {
                log.warn("could not read " + file + ", using defaults: " + e);
            }
        }
    }

    @Override
    public String get(String key, String defaultValue) {
        defaults.putIfAbsent(key, String.valueOf(defaultValue));
        return values.getProperty(key, defaultValue);
    }

    @Override
    public int getInt(String key, int defaultValue) {
        String v = get(key, Integer.toString(defaultValue)).trim();
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            log.warn("config " + key + "=" + v + " is not a whole number, using " + defaultValue);
            return defaultValue;
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        String v = get(key, Boolean.toString(defaultValue)).trim();
        if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) {
            return Boolean.parseBoolean(v);
        }
        log.warn("config " + key + "=" + v + " is not true/false, using " + defaultValue);
        return defaultValue;
    }

    @Override
    public Path file() {
        return file;
    }

    /** After onLoad: if there was no file and the mod asked for keys, write them with their defaults. */
    void writeDefaultsIfMissing(String modId) {
        if (existed || defaults.isEmpty()) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                Properties p = new Properties();
                p.putAll(defaults);
                p.store(w, "mc-lathe config for " + modId + " (defaults; edit and restart)");
            }
            ModLoader.log("wrote default config " + file);
        } catch (IOException e) {
            log.warn("could not write default config " + file + ": " + e);
        }
    }
}
