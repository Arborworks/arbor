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
    private record Decl(dev.danielstephenson.arbor.api.ConfigScope scope, boolean needsRestart) {}
    private final Map<String, Decl> declared = new java.util.concurrent.ConcurrentHashMap<>();
    /** Joined to a server: its values for shared keys, used by {@link #get} and never written to the file. */
    private volatile Map<String, String> fromServer = Map.of();
    /** Joined to a server: shared needs-restart keys whose server value differs (listed, not applied). */
    private volatile Map<String, String> restartDiffers = Map.of();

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
        String served = fromServer.get(key);
        if (served != null) {
            return served;
        }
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
    public void declare(String key, dev.danielstephenson.arbor.api.ConfigScope scope, boolean needsRestart) {
        declared.put(key, new Decl(scope, needsRestart));
    }

    boolean isShared(String key) {
        Decl d = declared.get(key);
        return d != null && d.scope == dev.danielstephenson.arbor.api.ConfigScope.SHARED;
    }

    boolean needsRestart(String key) {
        Decl d = declared.get(key);
        return d != null && d.needsRestart;
    }

    /** The value the server set for {@code key} while joined, or null. */
    String serverValue(String key) {
        return fromServer.get(key);
    }

    /** The server's value for a needs-restart key that differs from this player's, or null. */
    String restartServerValue(String key) {
        return restartDiffers.get(key);
    }

    /** This player's own value for {@code key} (the file, else the default), never the server's. */
    String ownValue(String key) {
        return entries().get(key);
    }

    /** Server side: the shared values (from the file, else the default) to send to joining players. */
    java.util.List<SharedSettings.Entry> sharedEntries(String modId) {
        java.util.List<SharedSettings.Entry> out = new java.util.ArrayList<>();
        Map<String, String> all = entries();
        new TreeMap<>(declared).forEach((key, d) -> {
            String v = all.get(key);
            if (d.scope == dev.danielstephenson.arbor.api.ConfigScope.SHARED && v != null) {
                out.add(new SharedSettings.Entry(modId, key, v, d.needsRestart));
            }
        });
        return out;
    }

    /**
     * Client side: takes the server's values for the keys this mod also declared shared (anything else is ignored,
     * so a server cannot reach a personal setting). Needs-restart keys are only recorded when they differ.
     * Returns whether a value the mod reads changed.
     */
    boolean applyServer(java.util.List<SharedSettings.Entry> told) {
        Map<String, String> applied = new TreeMap<>();
        Map<String, String> differs = new TreeMap<>();
        for (SharedSettings.Entry e : told) {
            if (!isShared(e.key())) {
                continue;
            }
            if (e.needsRestart() || needsRestart(e.key())) {
                if (!e.value().equals(ownValue(e.key()))) {
                    differs.put(e.key(), e.value());
                }
            } else {
                applied.put(e.key(), e.value());
            }
        }
        Map<String, String> before = fromServer;
        fromServer = Map.copyOf(applied);
        restartDiffers = Map.copyOf(differs);
        return !before.equals(fromServer);
    }

    /** Left the server: the player's own values are back. Returns whether a value the mod reads changed. */
    boolean revertServer() {
        boolean changed = !fromServer.isEmpty();
        fromServer = Map.of();
        restartDiffers = Map.of();
        return changed;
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

    /** The shared keys with their current values; the server's settings reload compares this before and after {@link #reload}. */
    Map<String, String> sharedValues() {
        Map<String, String> out = new TreeMap<>();
        Map<String, String> all = entries();
        declared.forEach((k, d) -> {
            if (d.scope == dev.danielstephenson.arbor.api.ConfigScope.SHARED && all.get(k) != null) {
                out.put(k, all.get(k));
            }
        });
        return out;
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
