package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModConfig;
import dev.danielstephenson.arbor.api.ModLogger;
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
    private volatile Properties values = new Properties();
    private final java.util.List<java.util.function.Consumer<ModConfig>> reloadListeners =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private final String modId;
    /** The mod's own onConfigChanged, set by the loader; run after the {@code onReload} callbacks. */
    private volatile java.util.function.Consumer<ModConfig> changed = c -> { };
    private final Map<String, String> defaults = new TreeMap<>();
    private final boolean existed;

    PropertiesConfig(Path file, ModLogger log) {
        this(file, log, "unknown");
    }

    PropertiesConfig(Path file, ModLogger log, String modId) {
        this.modId = modId;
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

    void changedHook(java.util.function.Consumer<ModConfig> hook) {
        this.changed = hook;
    }

    @Override
    public void onReload(java.util.function.Consumer<ModConfig> callback) {
        if (callback != null) {
            reloadListeners.add(callback);
        }
    }

    @Override
    public boolean reload() {
        Properties next = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                next.load(r);
            } catch (IOException | IllegalArgumentException e) {
                log.warn("could not reload " + file + ", keeping the old values: " + e);
                return false;
            }
        }
        values = next;
        for (java.util.function.Consumer<ModConfig> l : reloadListeners) {
            try {
                l.accept(this);
            } catch (Throwable t) {
                ModFailures.report(modId, "config onReload", t);
            }
        }
        try {
            changed.accept(this);
        } catch (Throwable t) {
            ModFailures.report(modId, "onConfigChanged", t);
        }
        return true;
    }

    /** The keys the Mods screen shows: those in the file and those the mod asked for, with the current values. */
    Map<String, String> entries() {
        Map<String, String> all = new TreeMap<>(defaults);
        for (String k : values.stringPropertyNames()) {
            all.put(k, values.getProperty(k));
        }
        return all;
    }

    /** The Mods screen's Save: the edited values replace the current ones and the file is written (temp file, then move). */
    void save(String modId, Map<String, String> edited) throws IOException {
        Properties next = new Properties();
        next.putAll(entries());
        next.putAll(edited);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            next.store(w, "arbor config for " + modId + " (saved from the Mods screen)");
        }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Properties merged = new Properties();
        merged.putAll(values);
        merged.putAll(next);
        values = merged;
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
                p.store(w, "arbor config for " + modId + " (defaults; edit and restart)");
            }
            ModLoader.log("wrote default config " + file);
        } catch (IOException e) {
            log.warn("could not write default config " + file + ": " + e);
        }
    }
}
