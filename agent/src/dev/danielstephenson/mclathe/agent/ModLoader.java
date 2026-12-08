package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.ClientEvents;
import dev.danielstephenson.mclathe.api.Commands;
import dev.danielstephenson.mclathe.api.Events;
import dev.danielstephenson.mclathe.api.LatheMod;
import dev.danielstephenson.mclathe.api.ModConfig;
import dev.danielstephenson.mclathe.api.ModContext;
import dev.danielstephenson.mclathe.api.ModLogger;
import dev.danielstephenson.mclathe.api.Side;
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
    private final Side side;
    private final EventBus bus;
    private final CommandRegistry commands;
    private final List<String> loaded = new CopyOnWriteArrayList<>();

    /** Config files go in {@code config/} next to the mods folder. */
    ModLoader(Path modsDir, Side side, EventBus bus, CommandRegistry commands) {
        this.modsDir = modsDir;
        this.configDir = modsDir.toAbsolutePath().normalize().resolveSibling("config");
        this.side = side;
        this.bus = bus;
        this.commands = commands;
    }

    /** Returns the ids of the mods that loaded. A mod that throws in onLoad is logged and skipped. */
    List<String> loadAll() throws IOException {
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
        ClassLoader modLoader = new URLClassLoader("mc-lathe-mods", jars.toArray(URL[]::new),
                ModLoader.class.getClassLoader());
        for (ServiceLoader.Provider<LatheMod> provider :
                ServiceLoader.load(LatheMod.class, modLoader).stream().toList()) {
            try {
                LatheMod mod = provider.get();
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
        return new ModContext() {
            @Override public ModLogger logger() { return logger; }
            @Override public Events events() { return events; }
            @Override public ClientEvents clientEvents() { return clientEvents; }
            @Override public Commands commands() { return modCommands; }
            @Override public ModConfig config() { return config; }
            @Override public Side side() { return side; }
            @Override public List<String> loadedMods() { return mods; }
        };
    }

    private static ModLogger logger(String id) {
        return new ModLogger() {
            @Override public void info(String message) { System.out.println("[mc-lathe/" + id + "] " + message); }
            @Override public void warn(String message) { System.err.println("[mc-lathe/" + id + "] WARN " + message); }
        };
    }

    static void log(String message) {
        System.out.println("[mc-lathe] " + message);
    }
}
