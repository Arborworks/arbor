package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.Commands;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModConfig;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Side;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Finds mod jars in a folder and calls each mod's {@code onLoad}. */
final class ModLoader {
    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");

    private final Path modsDir;
    private final Path configDir;
    private final Path dataDir;
    private final java.util.Map<Path, FileDataStore> stores = new java.util.concurrent.ConcurrentHashMap<>();
    private final Side side;
    private final EventBus bus;
    private final CommandRegistry commands;
    private final List<String> loaded = new CopyOnWriteArrayList<>();
    private final VirtualItems.Registry items = new VirtualItems.Registry();

    /** Config files go in {@code config/} next to the mods folder. */
    ModLoader(Path modsDir, Side side, EventBus bus, CommandRegistry commands) {
        this.modsDir = modsDir;
        this.configDir = modsDir.toAbsolutePath().normalize().resolveSibling("config");
        this.dataDir = modsDir.toAbsolutePath().normalize().resolveSibling("arbor-data");
        this.side = side;
        this.bus = bus;
        this.commands = commands;
        bus.modList(this::loadedMods);
    }

    /** The data folder's name before the project was renamed to Arbor (12-2026). */
    static final String OLD_DATA_DIR = "mc-lathe-data";

    /**
     * A server that ran the old build keeps its mod data in {@code mc-lathe-data/}: move it to
     * {@code arbor-data/} once (a rename in the same folder, nothing copied or rewritten). If both
     * exist, neither is touched and the old one is reported.
     */
    void migrateOldDataDir() {
        Path old = dataDir.resolveSibling(OLD_DATA_DIR);
        if (!Files.isDirectory(old)) {
            return;
        }
        if (Files.exists(dataDir)) {
            log("both " + old + " and " + dataDir + " exist; using " + dataDir + ", " + OLD_DATA_DIR + " left as it is");
            return;
        }
        try {
            Files.move(old, dataDir);
            log("moved mod data " + old + " -> " + dataDir + " (project renamed to Arbor)");
        } catch (IOException | RuntimeException e) {
            log("could not move " + old + " to " + dataDir + " (" + e + "); old mod data not used");
        }
    }

    /** Returns the ids of the mods that loaded. A mod that throws in onLoad is logged and skipped. */
    List<String> loadAll() throws IOException {
        migrateOldDataDir();
        if (!Files.isDirectory(modsDir)) {
            log("no mods folder at " + modsDir.toAbsolutePath() + "; nothing to load");
            return loadedMods();
        }
        List<URL> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(modsDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".jar")).sorted().toList()) {
                jars.add(p.toUri().toURL());
            }
        }
        // Parent = the agent's loader, so mods see the API (which is in the agent jar).
        ClassLoader modLoader = new URLClassLoader("arbor-mods", jars.toArray(URL[]::new),
                ModLoader.class.getClassLoader());
        for (ServiceLoader.Provider<ArborMod> provider :
                ServiceLoader.load(ArborMod.class, modLoader).stream().toList()) {
            try {
                ArborMod mod = provider.get();
                String id = mod.id();
                if (id == null || !ID.matcher(id).matches() || loaded.contains(id)) {
                    log("mod " + provider.type().getName() + " has an invalid or duplicate id " + id + ", skipped");
                    continue;
                }
                ModLogger logger = logger(id);
                PropertiesConfig config = new PropertiesConfig(configDir.resolve(id + ".properties"), logger);
                loaded.add(id);
                try {
                    mod.onLoad(context(id, logger, config));
                } catch (Throwable t) {
                    loaded.remove(id);
                    throw t;
                }
                config.writeDefaultsIfMissing(id);
                log("loaded mod " + id + " (" + provider.type().getName() + ")");
            } catch (Throwable t) {
                log("mod " + provider.type().getName() + " failed to load: " + t);
            }
        }
        return loadedMods();
    }

    List<String> loadedMods() {
        return Collections.unmodifiableList(loaded);
    }

    private ModContext context(String id, ModLogger logger, ModConfig config) {
        Events events = bus.events(id);
        ClientEvents clientEvents = bus.clientEvents(id);
        Commands modCommands = commands.forMod(id);
        List<String> mods = loadedMods();
        var scheduler = bus.scheduler().forMod(id);
        Path modData = dataDir.resolve(id);
        var network = bus.network(id);
        var content = new VirtualItems(id, items, logger);
        return new ModContext() {
            @Override public String gameVersion() {
                String v = ArborAgent.GAME_VERSION.get();
                return v == null ? "unknown" : v;
            }
            @Override public dev.danielstephenson.arbor.api.Server server() { return bus.server(); }
            @Override public dev.danielstephenson.arbor.api.Scheduler scheduler() { return scheduler; }
            @Override public dev.danielstephenson.arbor.api.DataStore serverData() {
                return store(modData.resolve("server.properties"));
            }
            @Override public dev.danielstephenson.arbor.api.DataStore playerData(java.util.UUID player) {
                if (player == null) {
                    throw new IllegalArgumentException("player UUID is null");
                }
                return store(modData.resolve("players").resolve(player + ".properties"));
            }
            @Override public ModLogger logger() { return logger; }
            @Override public Events events() { return events; }
            @Override public ClientEvents clientEvents() { return clientEvents; }
            @Override public Commands commands() { return modCommands; }
            @Override public ModConfig config() { return config; }
            @Override public Side side() { return side; }
            @Override public List<String> loadedMods() { return mods; }
            @Override public dev.danielstephenson.arbor.api.Network network() { return network; }
            @Override public dev.danielstephenson.arbor.api.Content content() { return content; }
        };
    }

    /** One store per file, shared, so two handles on the same file never overwrite each other. */
    private FileDataStore store(Path file) {
        return stores.computeIfAbsent(file, FileDataStore::new);
    }

    private static ModLogger logger(String id) {
        return new ModLogger() {
            @Override public void info(String message) { System.out.println("[arbor/" + id + "] " + message); }
            @Override public void warn(String message) { System.err.println("[arbor/" + id + "] WARN " + message); }
        };
    }

    static void log(String message) {
        System.out.println("[arbor] " + message);
    }
}
