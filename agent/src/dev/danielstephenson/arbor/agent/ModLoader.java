package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.Commands;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModConfig;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModDependency;
import dev.danielstephenson.arbor.api.ModInfo;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Side;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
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
    private final List<ModInfo> infos = new CopyOnWriteArrayList<>();
    private final ServiceRegistry services = new ServiceRegistry();
    private final VirtualItems.Registry items = new VirtualItems.Registry();
    /** Mod id -> the experimental features its descriptor opts into. */
    private final java.util.Map<String, java.util.Set<String>> experimental = new java.util.concurrent.ConcurrentHashMap<>();

    /** Loaded mods and their configs, for the shared settings (server: what to send; client: what to apply). */
    private final java.util.Map<String, PropertiesConfig> configs = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, ArborMod> modsById = new java.util.concurrent.ConcurrentHashMap<>();

    /** Config files go in {@code config/} next to the mods folder. */
    ModLoader(Path modsDir, Side side, EventBus bus, CommandRegistry commands) {
        this.modsDir = modsDir;
        this.configDir = modsDir.toAbsolutePath().normalize().resolveSibling("config");
        this.dataDir = modsDir.toAbsolutePath().normalize().resolveSibling("arbor-data");
        Permissions.init(configDir, null);
        this.side = side;
        this.bus = bus;
        bus.onEntityRemoved(this::entityRemoved);
        this.commands = commands;
        bus.modList(this::loadedMods);
        bus.recipePacks().configure(modsDir.toAbsolutePath().normalize().resolveSibling("arbor-packs"),
                id -> java.util.Optional.ofNullable(items.byId(id)));
        bus.modRegistry().modsDir(modsDir);
        bus.networking().sharedSettings(this::sharedSettingsWire, this::serverSettings);
        bus.modRegistry().serverSettingNotes(this::serverSettingNotes);
    }

    /** {@code /arbor settings}: list, re-read and resend the shared config values. */
    SettingsAdmin settingsAdmin() {
        return new SettingsAdmin() {
            @Override public List<String> lines() {
                List<String> out = new java.util.ArrayList<>();
                new java.util.TreeMap<>(configs).forEach((id, c) -> c.sharedEntries(id).forEach(e ->
                        out.add(e.mod() + "." + e.key() + " = " + e.value() + (e.needsRestart() ? " (needs restart)" : ""))));
                return out;
            }

            @Override public int reload() {
                int changed = 0;
                for (PropertiesConfig c : configs.values()) {
                    java.util.Map<String, String> before = c.sharedValues();
                    c.reload();
                    changed += before.equals(c.sharedValues()) ? 0 : 1;
                }
                log("settings: re-read " + configs.size() + " config file(s), " + changed + " mod(s) with a changed shared value");
                return changed;
            }

            @Override public void resend() {
                log("settings: sending the shared settings to joined Arbor clients");
                bus.networking().sharedSettingsChanged();
            }
        };
    }

    /** Server side: every loaded mod's shared values, in the wire form (empty when no mod declared one). */
    private byte[] sharedSettingsWire() {
        java.util.List<SharedSettings.Entry> all = new java.util.ArrayList<>();
        new java.util.TreeMap<>(configs).forEach((id, c) -> all.addAll(c.sharedEntries(id)));
        return all.isEmpty() ? new byte[0] : SharedSettings.encode(all).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Client side: the server's shared values arrived ({@code data}), or the server was left ({@code null}).
     * Values are held in memory only; a mod whose value changed gets {@code onConfigChanged}.
     */
    private void serverSettings(byte[] data) {
        java.util.List<SharedSettings.Entry> told = data == null ? java.util.List.of()
                : SharedSettings.decode(new String(data, java.nio.charset.StandardCharsets.UTF_8));
        int applied = 0;
        int restart = 0;
        for (var e : new java.util.TreeMap<>(configs).entrySet()) {
            String id = e.getKey();
            PropertiesConfig config = e.getValue();
            boolean changed = data == null ? config.revertServer()
                    : config.applyServer(told.stream().filter(t -> t.mod().equals(id)).toList());
            if (changed) {
                applied++;
                ArborMod mod = modsById.get(id);
                try {
                    mod.onConfigChanged(config);
                } catch (Throwable t) {
                    ModFailures.report(id, "onConfigChanged", t);
                }
            }
        }
        if (data == null) {
            if (applied > 0) {
                log("shared settings: left the server, " + applied + " mod(s) back to their own values");
            }
            return;
        }
        for (String note : serverSettingNotes()) {
            log("shared settings: " + note);
            restart += note.contains("needs a restart") ? 1 : 0;
        }
        log("shared settings: the server's values reached " + applied + " mod(s), " + restart + " setting(s) need a restart");
    }

    /** What the joined server's shared settings did here, one line each, for the Mods screen. */
    private java.util.List<String> serverSettingNotes() {
        java.util.List<String> out = new java.util.ArrayList<>();
        new java.util.TreeMap<>(configs).forEach((id, c) -> c.entries().keySet().forEach(key -> {
            String served = c.serverValue(key);
            String later = c.restartServerValue(key);
            if (served != null) {
                out.add(id + "." + key + " = " + served + " (yours: " + c.ownValue(key) + ")");
            } else if (later != null) {
                out.add(id + "." + key + " = " + later + " needs a restart (yours: " + c.ownValue(key) + ")");
            }
        }));
        return out;
    }

    private static final Pattern NOT_LOADED = Pattern.compile("mod (\\S+)(?: \\([^)]*\\))? not loaded: (.*)");

    /** Logs {@code message}; a "mod X not loaded: why" line is also listed on the Mods screen. */
    private void report(String message) {
        log(message);
        java.util.regex.Matcher m = NOT_LOADED.matcher(message);
        if (m.matches()) {
            bus.modRegistry().notLoaded(m.group(1), m.group(2));
        }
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
        Map<Path, ModDescriptors> descriptors = new HashMap<>();
        try (Stream<Path> files = Files.list(modsDir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".jar")).sorted().toList()) {
                jars.add(p.toUri().toURL());
                descriptors.put(p.toAbsolutePath().normalize(), ModDescriptors.of(p));
            }
        }
        // Parent = the agent's loader, so mods see the API (which is in the agent jar). One loader for
        // every mod jar: a mod that depends on another sees that mod's classes (its API types).
        ClassLoader modLoader = new URLClassLoader("arbor-mods", jars.toArray(URL[]::new),
                ModLoader.class.getClassLoader());
        Permissions.init(configDir, modLoader);
        List<ModResolver.Candidate> candidates = new ArrayList<>();
        Iterator<ServiceLoader.Provider<ArborMod>> found = ServiceLoader.load(ArborMod.class, modLoader).stream().iterator();
        for (int errors = 0; errors < 100; ) {
            ServiceLoader.Provider<ArborMod> provider;
            try {
                if (!found.hasNext()) {
                    break;
                }
                provider = found.next();
            } catch (ServiceConfigurationError e) {
                errors++;
                ModFailures.report("unknown", "mod discovery", e);
                continue;
            }
            candidate(provider, descriptors, experimental, this::report).ifPresent(candidates::add);
        }
        discoverDataMods(candidates);
        Set<String> failed = new HashSet<>();
        for (ModResolver.Candidate c : ModResolver.resolve(candidates, Versions.ARBOR, this::report)) {
            ModInfo info = c.info();
            String id = info.id();
            ArborMod mod = (ArborMod) c.source();
            String type = mod.getClass().getName();
            Optional<ModDependency> lost = info.depends().stream().filter(d -> failed.contains(d.id())).findFirst();
            if (lost.isPresent()) {
                report("mod " + id + " not loaded: dependency " + lost.get().id() + " failed to load");
                failed.add(id);
                continue;
            }
            ModLogger logger = logger(id);
            PropertiesConfig config = new PropertiesConfig(configDir.resolve(id + ".properties"), logger, id);
            config.changedHook(mod::onConfigChanged);
            configs.put(id, config);
            loaded.add(id);
            modsById.put(id, mod);
            infos.add(info);
            bus.modRegistry().add(info(mod, info, mod.getClass()));
            modJars.put(id, jarOf(mod.getClass()));
            try {
                mod.onLoad(context(id, logger, config));
                config.writeDefaultsIfMissing(id);
                autoConfigScreen(mod, info, config, logger);
                log("loaded mod " + id + (info.version().equals("unknown") ? "" : " " + info.version()) + " (" + type + ")");
            } catch (Throwable t) {
                loaded.remove(id);
                configs.remove(id);
                modsById.remove(id);
                infos.remove(info);
                bus.modRegistry().remove(id);
                services.removeAll(id);
                bus.removeHolograms(id);
                bus.removeModels(id);
                failed.add(id);
                ModFailures.report(id, "onLoad", t);
                bus.modRegistry().notLoaded(id, "failed while loading: " + t);
            }
        }
        return loadedMods();
    }

    /**
     * {@code /arbor reload <mod>}: re-reads the mod's config file and tells the mod. A one-line result for the
     * operator; the mod's {@code onReload} and {@code onConfigChanged} run on the calling (server) thread.
     */
    String reloadConfig(String id) {
        PropertiesConfig config = configs.get(id);
        if (config == null) {
            return "no loaded mod called " + id + " (loaded: " + String.join(", ", loadedMods()) + ")";
        }
        boolean ok = config.reload();
        log("reloaded config of " + id + ": " + (ok ? "ok" : "failed"));
        return ok ? "reloaded config/" + config.file().getFileName() + " for " + id
                : "could not read config/" + config.file().getFileName() + "; kept the old values (see the log)";
    }

    /** Data mods (docs/data-mods.md): {@code mods/<folder>/arbor-mod.json} and {@code arbor-mod.json} inside a jar. */
    private void discoverDataMods(List<ModResolver.Candidate> candidates) throws IOException {
        List<Path> sources;
        try (Stream<Path> files = Files.list(modsDir)) {
            sources = files.filter(f -> Files.isDirectory(f) || f.toString().endsWith(".jar")).sorted().toList();
        }
        for (Path p : sources) {
            String name = p.getFileName().toString();
            String text = null;
            try {
                if (Files.isDirectory(p)) {
                    Path file = p.resolve(DataMod.FILE);
                    text = Files.isRegularFile(file) ? Files.readString(file) : null;
                } else {
                    try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(p.toFile())) {
                        java.util.zip.ZipEntry entry = zip.getEntry(DataMod.FILE);
                        if (entry != null) {
                            text = new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                report("mod " + name.replaceAll("\\s", "_") + " not loaded: could not read " + DataMod.FILE + " (" + e + ")");
                continue;
            }
            if (text == null) {
                continue;
            }
            try {
                DataMod data = DataMod.parse(name + "/" + DataMod.FILE, text);
                candidates.add(new ModResolver.Candidate(data.info, data.mod()));
            } catch (RuntimeException e) {
                String id = DataMod.peekId(text);
                report("mod " + (id != null ? id : name.replaceAll("\\s", "_")) + " not loaded: " + e.getMessage());
            }
        }
    }

    /** A mod with a config file and no config screen of its own gets one made from the file's properties. */
    private void autoConfigScreen(ArborMod mod, ModInfo info, PropertiesConfig config, ModLogger logger) {
        ModRegistry registry = bus.modRegistry();
        if (registry.configScreen(info.id()) == null && Files.isRegularFile(config.file()) && !config.entries().isEmpty()) {
            registry.setConfigScreen(info.id(), ConfigScreens.auto(mod, info.id(), info(mod, info, mod.getClass()).name(), config, logger));
        }
    }

    /** One discovered mod: instantiated, id checked, descriptor matched; empty (and logged) if unusable. */
    private static Optional<ModResolver.Candidate> candidate(ServiceLoader.Provider<ArborMod> provider,
                                                            Map<Path, ModDescriptors> descriptors,
                                                            Map<String, java.util.Set<String>> experimental,
                                                            java.util.function.Consumer<String> report) {
        String type = provider.type().getName();
        ArborMod mod;
        String id;
        try {
            mod = provider.get();
            id = mod.id();
        } catch (Throwable t) {
            ModFailures.report(type, "entry point", t);
            report.accept("mod " + type + " not loaded: failed to start: " + t);
            return Optional.empty();
        }
        if (id == null || !ID.matcher(id).matches()) {
            report.accept("mod " + type + " not loaded: invalid id " + id);
            return Optional.empty();
        }
        ModDescriptors d = descriptors.get(jarOf(provider.type()));
        if (d == null || d.text == null) {
            return Optional.of(new ModResolver.Candidate(ModDescriptor.plain(id), mod));
        }
        try {
            ModInfo info = ModDescriptor.parse(d.text);
            if (!info.id().equals(id)) {
                report.accept("mod " + type + " not loaded: " + ModDescriptor.FILE + " says id " + info.id() + " but the mod says " + id);
                return Optional.empty();
            }
            experimental.put(id, ModDescriptor.experimental(d.text));
            return Optional.of(new ModResolver.Candidate(info, mod));
        } catch (IllegalArgumentException e) {
            report.accept("mod " + id + " (" + type + ") not loaded: " + e.getMessage());
            return Optional.empty();
        }
    }

    private final Map<String, Path> modJars = new java.util.concurrent.ConcurrentHashMap<>();

    private static Path jarOf(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        } catch (Exception e) {
            return Path.of("?");
        }
    }

    /** A jar's descriptor text (null = none or unreadable; the latter is logged). */
    private static final class ModDescriptors {
        final String text;

        private ModDescriptors(String text) { this.text = text; }

        static ModDescriptors of(Path jar) {
            try {
                return new ModDescriptors(ModDescriptor.read(jar));
            } catch (IOException | RuntimeException e) {
                log("could not read " + jar.getFileName() + " (" + e + "); loading it without a descriptor");
                return new ModDescriptors(null);
            }
        }
    }

    /** Display info for the Mods screen: the descriptor's name and version, else the mod's own
     *  {@code name()}/{@code version()}, else the jar manifest's version. */
    private static ModRegistry.Info info(ArborMod mod, ModInfo meta, Class<?> type) {
        String id = meta.id();
        String name = meta.name();
        if (name == null || name.isBlank() || name.equals(id)) {
            name = mod.name();
        }
        String version = "unknown".equals(meta.version()) ? null : meta.version();
        if (version == null || version.isEmpty()) {
            version = mod.version();
        }
        if (version == null || version.isEmpty()) {
            Package pkg = type.getPackage();
            version = pkg == null || pkg.getImplementationVersion() == null ? "" : pkg.getImplementationVersion();
        }
        return new ModRegistry.Info(id, name == null || name.isBlank() ? id : name, version);
    }

    List<String> loadedMods() {
        return Collections.unmodifiableList(loaded);
    }

    // package-private for ModRobustnessTest
    ModContext context(String id, ModLogger logger, ModConfig config) {
        Events events = bus.events(id);
        ClientEvents clientEvents = bus.clientEvents(id);
        Commands modCommands = commands.forMod(id);
        List<String> mods = loadedMods();
        var scheduler = bus.scheduler().forMod(id);
        Path modData = dataDir.resolve(id);
        var network = bus.network(id);
        var content = new VirtualItems(id, items, logger, bus.registeredItems(), bus.registeredBlocks(), bus.recipePacks(),
                experimental.getOrDefault(id, java.util.Set.of()).contains(VirtualItems.EXPERIMENTAL_REGISTRIES));
        content.blocks(new VirtualBlocks(id, side, modData, logger, events, scheduler, bus::server, items::byId));
        var modServices = services.forMod(id);
        return new ModContext() {
            @Override public byte[] resource(String path) {
                return ModResources.read(modJars.get(id), path);
            }
            @Override public String gameVersion() {
                String v = ArborAgent.GAME_VERSION.get();
                return v == null ? "unknown" : v;
            }
            @Override public dev.danielstephenson.arbor.api.Server server() { return bus.server(id); }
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
            @Override public dev.danielstephenson.arbor.api.PlayerSave playerSave(dev.danielstephenson.arbor.api.Player player) {
                return Facades.playerSave(id, player);
            }
            @Override public dev.danielstephenson.arbor.api.DataStore data(String name) {
                if (name == null || !DATA_NAME.matcher(name).matches()) {
                    throw new IllegalArgumentException("data name must be 1-64 of a-z 0-9 _ -: " + name);
                }
                return store(modData.resolve(name + ".properties"));
            }
            @Override public dev.danielstephenson.arbor.api.DataStore entityData(java.util.UUID entity) {
                if (entity == null) {
                    throw new IllegalArgumentException("entity UUID is null");
                }
                return store(modData.resolve("entities").resolve(entity + ".properties"));
            }
            @Override public java.util.Set<java.util.UUID> knownEntities() {
                return ModLoader.this.knownPlayers(modData.resolve("entities"));
            }
            @Override public java.util.Set<java.util.UUID> knownPlayers() {
                return ModLoader.this.knownPlayers(modData.resolve("players"));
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
            @Override public String arborVersion() { return Versions.ARBOR; }
            @Override public List<ModInfo> modInfos() { return Collections.unmodifiableList(infos); }
            @Override public dev.danielstephenson.arbor.api.Services services() { return modServices; }
        };
    }

    /**
     * An entity was removed for good: drops every mod's side data for it ({@code entities/<uuid>.properties}).
     * Nothing is ever stored in the entity itself, so this is the whole cleanup.
     */
    private void entityRemoved(java.util.UUID id) {
        for (String mod : loadedMods()) {
            Path file = dataDir.resolve(mod).resolve("entities").resolve(id + ".properties");
            FileDataStore open = stores.remove(file);
            try {
                if (open != null) {
                    open.removeAll(new java.util.ArrayList<>(open.keys()));
                } else {
                    Files.deleteIfExists(file);
                }
            } catch (java.io.IOException | java.io.UncheckedIOException e) {
                log("could not delete " + file + ": " + e);
            }
        }
    }

    private static final java.util.regex.Pattern DATA_NAME = java.util.regex.Pattern.compile("[a-z0-9_-]{1,64}");

    /** UUIDs with a non-empty player store: files on disk plus stores made this run (a removed player is gone). */
    private java.util.Set<java.util.UUID> knownPlayers(Path dir) {
        var names = new java.util.TreeSet<String>();
        if (Files.isDirectory(dir)) {
            try (var files = Files.list(dir)) {
                files.forEach(f -> names.add(f.getFileName().toString()));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException("could not list " + dir, e);
            }
        }
        stores.keySet().stream().filter(f -> dir.equals(f.getParent())).forEach(f -> names.add(f.getFileName().toString()));
        var ids = new java.util.LinkedHashSet<java.util.UUID>();
        for (String n : names) {
            if (!n.endsWith(".properties")) {
                continue;
            }
            String stem = n.substring(0, n.length() - ".properties".length());
            java.util.UUID id;
            try {
                id = java.util.UUID.fromString(stem);
            } catch (IllegalArgumentException notAPlayer) {
                continue;
            }
            // fromString also takes short forms ("1-1-1-1-1"); only the name playerData() writes counts
            if (id.toString().equals(stem) && store(dir.resolve(n)).hasData()) {
                ids.add(id);
            }
        }
        return Collections.unmodifiableSet(ids);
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
