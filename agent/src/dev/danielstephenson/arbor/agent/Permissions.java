package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.PermissionProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * Permission nodes: the first {@link PermissionProvider} (from the mod jars, by ServiceLoader) that answers decides;
 * else {@code config/arbor-permissions.properties} ({@link PermissionTable}); else the node's default operator level.
 * The file is re-read when it changes (checked at most once a second), so edits apply without a restart. A missing
 * file means defaults; a file that cannot be read keeps the last good table. Nothing here throws.
 */
final class Permissions {
    /** A node nothing declared defaults to game masters. */
    static final int UNDECLARED_LEVEL = 2;
    private static final long RECHECK_NANOS = 1_000_000_000L;

    private static final Map<String, Integer> declared = new ConcurrentHashMap<>();
    private static final Set<String> warnedProviders = new HashSet<>();
    private static volatile ClassLoader modLoader;
    private static volatile List<PermissionProvider> providers;
    private static volatile Path file = Path.of("config", "arbor-permissions.properties");
    private static volatile PermissionTable table = PermissionTable.EMPTY;
    private static volatile long checkedAt;
    private static volatile String stamp = "";

    private Permissions() {}

    /** Set once the mod jars are on a class loader (providers are looked up in it, lazily). */
    static void init(Path configDir, ClassLoader mods) {
        file = configDir.resolve("arbor-permissions.properties");
        modLoader = mods;
        providers = null;
        table = PermissionTable.EMPTY;
        stamp = "";
        checkedAt = 0;
    }

    static void declare(String node, int level) {
        declared.put(node, level);
    }

    static int defaultLevel(String node) {
        return declared.getOrDefault(node, UNDECLARED_LEVEL);
    }

    /** Providers, then the file, then {@code opLevel >= defaultLevel}. */
    static boolean check(UUID id, String name, String node, int defaultLevel, IntSupplier opLevel) {
        if (node == null) {
            return false;
        }
        for (PermissionProvider p : providers()) {
            try {
                Optional<Boolean> answer = p.check(id, name, node, defaultLevel);
                if (answer != null && answer.isPresent()) {
                    return answer.get();
                }
            } catch (RuntimeException | LinkageError e) {
                warnOnce(p.getClass().getName(), "permission provider " + p.getClass().getName() + " failed, ignored: " + e);
            }
        }
        Boolean fromFile = currentTable().lookup(id, name, node);
        if (fromFile != null) {
            return fromFile;
        }
        return defaultLevel <= 0 || opLevel.getAsInt() >= defaultLevel;
    }

    /** Whether the player behind {@code handle} (a ServerPlayer) holds {@code node}. */
    static boolean checkPlayer(Object handle, String node, int defaultLevel) {
        return check(GameAccess.uuid(handle), Facades.playerName(handle), node, defaultLevel,
                () -> GameAccess.permissionLevel(handle));
    }

    /** Whether a command source (a CommandSourceStack) holds {@code node}: a player by its nodes, anything else by op level. */
    static boolean checkSource(Object source, String node, int defaultLevel) {
        Object player = Facades.call(source, "getPlayer");
        if (player != null) {
            return checkPlayer(player, node, defaultLevel);
        }
        return defaultLevel <= 0 || GameAccess.permissionLevel(source) >= defaultLevel;
    }

    private static List<PermissionProvider> providers() {
        List<PermissionProvider> found = providers;
        if (found != null) {
            return found;
        }
        ClassLoader loader = modLoader;
        if (loader == null) {
            return List.of();   // mods not loaded yet: ask again next time
        }
        List<PermissionProvider> list = new ArrayList<>();
        try {
            var it = ServiceLoader.load(PermissionProvider.class, loader).iterator();
            while (true) {
                try {
                    if (!it.hasNext()) {
                        break;
                    }
                    list.add(it.next());
                } catch (ServiceConfigurationError e) {
                    ModLoader.log("a permission provider could not be loaded, skipped: " + e.getMessage());
                }
            }
        } catch (RuntimeException | ServiceConfigurationError e) {
            ModLoader.log("permission providers could not be listed: " + e);
        }
        if (!list.isEmpty()) {
            ModLoader.log("permission provider(s): " + list.stream().map(p -> p.getClass().getName()).toList());
        }
        providers = List.copyOf(list);
        return providers;
    }

    private static PermissionTable currentTable() {
        long now = System.nanoTime();
        if (now - checkedAt < RECHECK_NANOS && checkedAt != 0) {
            return table;
        }
        checkedAt = now;
        Path f = file;
        try {
            String s = Files.exists(f) ? Files.getLastModifiedTime(f).toMillis() + ":" + Files.size(f) : "";
            if (!s.equals(stamp)) {
                stamp = s;
                if (s.isEmpty()) {
                    table = PermissionTable.EMPTY;
                    ModLoader.log("permissions: no " + f.getFileName() + ", using operator-level defaults");
                } else {
                    table = PermissionTable.parse(Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8),
                            w -> ModLoader.log("permissions: " + f.getFileName() + " " + w));
                    ModLoader.log("permissions: read " + f.getFileName());
                }
            }
        } catch (IOException | RuntimeException e) {   // unreadable or not UTF-8: keep the last table
            ModLoader.log("permissions: could not read " + f.getFileName() + ", keeping the previous rules: " + e);
        }
        return table;
    }

    private static void warnOnce(String key, String message) {
        synchronized (warnedProviders) {
            if (warnedProviders.add(key)) {
                ModLoader.log(message);
            }
        }
    }
}
