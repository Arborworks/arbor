package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModScreen;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/** What the Mods screen shows about the loaded mods: display info and each mod's optional config screen. */
final class ModRegistry {
    /** One loaded mod; {@code version} is empty when unknown. */
    record Info(String id, String name, String version) {
        /** "id  v1.2  Name" (the version and the name are left out when unknown or equal to the id). */
        String line() {
            StringBuilder b = new StringBuilder(id);
            if (!version.isEmpty()) {
                b.append("  v").append(version);
            }
            if (!name.equals(id)) {
                b.append("  ").append(name);
            }
            return b.toString();
        }
    }

    private final List<Info> mods = new CopyOnWriteArrayList<>();
    private final Map<String, Supplier<ModScreen>> configScreens = new ConcurrentHashMap<>();

    void add(Info info) {
        mods.add(info);
    }

    void remove(String id) {
        mods.removeIf(i -> i.id().equals(id));
        configScreens.remove(id);
    }

    List<Info> mods() {
        return mods;
    }

    void setConfigScreen(String modId, Supplier<ModScreen> screen) {
        if (screen == null) {
            throw new IllegalArgumentException("config screen supplier is null");
        }
        configScreens.put(modId, screen);
    }

    Supplier<ModScreen> configScreen(String modId) {
        return configScreens.get(modId);
    }
}
