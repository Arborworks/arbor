package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Player;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Properties;
import java.util.function.Supplier;

/**
 * Connects {@link WorldModSets} to the game. On a dedicated server the check runs once the server has started
 * (the world is named by {@code level-name} in {@code server.properties}); the warning goes to the log and to
 * every operator who joins during this run. On a client it runs when a single-player world is joined and the player
 * sees a chat line and a toast. Joining someone else's server is not a world of this machine, so nothing is recorded.
 * A failure here is logged and never stops the game.
 */
final class WorldModSetNotices {
    private final Supplier<Path> modsDir;
    private volatile String serverWarning;

    WorldModSetNotices(Supplier<Path> modsDir) {
        this.modsDir = modsDir;
    }

    /** The dedicated server started: compare and record; remember the warning for operators who join. */
    void serverStarted() {
        Path mods = modsDir.get();
        if (mods == null) {
            return;
        }
        String world = levelName(mods.resolveSibling("server.properties"));
        serverWarning = check(mods, world);
    }

    /** An operator who joins hears about a changed mod set once per join; others are not bothered. */
    void playerJoined(Player player) {
        String w = serverWarning;
        if (w != null && player.permissionLevel() >= 2) {
            try {
                player.sendMessage("[Arbor] " + w);
            } catch (RuntimeException e) {
                ModLoader.log("could not tell " + player.name() + " about the changed mod set: " + e);
            }
        }
    }

    /** A client joined a world: only a single-player world (the game's own integrated server) is checked. */
    void clientJoined(Object minecraft, ClientAccess client) {
        Path mods = modsDir.get();
        if (mods == null || minecraft == null) {
            return;
        }
        try {
            Object integrated = Reflect.call(minecraft, "getSingleplayerServer");
            if (integrated == null) {
                return;
            }
            String world = String.valueOf(Reflect.call(Reflect.call(integrated, "getWorldData"), "getLevelName"));
            String warning = check(mods, world);
            if (warning != null) {
                client.client(minecraft).showMessage("[Arbor] " + warning);
                client.toast("Arbor: mods changed", "This world last ran with a different mod set.");
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not check the world's mod set: " + e);
        }
    }

    /** Compares and records; logs the result; returns the warning text or null. */
    private static String check(Path mods, String world) {
        try {
            Path dataDir = mods.toAbsolutePath().normalize().resolveSibling("arbor-data");
            WorldModSets.Outcome outcome = WorldModSets.check(dataDir, world, WorldModSets.scan(mods), Instant.now());
            String warning = WorldModSets.warning(world, outcome);
            switch (outcome.result()) {
                case FIRST_RUN -> ModLoader.log("world \"" + world + "\": mod set recorded (first run with Arbor)");
                case SAME -> ModLoader.log("world \"" + world + "\": same mod set as its last run");
                case CHANGED -> ModLoader.log("WARNING: " + warning);
            }
            return warning;
        } catch (IOException | RuntimeException e) {
            ModLoader.log("could not check the world's mod set: " + e);
            return null;
        }
    }

    private static String levelName(Path properties) {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(properties)) {
            p.load(in);
        } catch (IOException e) {
            return "world";
        }
        String name = p.getProperty("level-name", "world").trim();
        return name.isEmpty() ? "world" : name;
    }
}
