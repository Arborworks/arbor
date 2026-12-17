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

    /** A mod that was found but not loaded, and why (shown on the Mods screen). */
    record NotLoaded(String id, String reason) {}

    private final List<Info> mods = new CopyOnWriteArrayList<>();
    private final List<NotLoaded> notLoaded = new CopyOnWriteArrayList<>();
    private volatile java.nio.file.Path modsDir;
    private final Map<String, Supplier<ModScreen>> configScreens = new ConcurrentHashMap<>();

    private volatile Supplier<List<String>> serverSettingNotes = List::of;

    /** The Mods screen's lines about the joined server's shared settings (what is applied, what needs a restart). */
    void serverSettingNotes(Supplier<List<String>> notes) {
        serverSettingNotes = notes;
    }

    List<String> serverSettingNotes() {
        return serverSettingNotes.get();
    }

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

    void notLoaded(String id, String reason) {
        notLoaded.removeIf(n -> n.id().equals(id));
        notLoaded.add(new NotLoaded(id, reason));
    }

    List<NotLoaded> notLoaded() {
        return notLoaded;
    }

    /** The folder the mods were loaded from (absolute), or null before the loader ran. */
    java.nio.file.Path modsDir() {
        return modsDir;
    }

    void modsDir(java.nio.file.Path dir) {
        modsDir = dir.toAbsolutePath().normalize();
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
