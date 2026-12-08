package net.minecraft.client.resources.language;

import java.util.Map;

/** Test stand-in (not game code): the private final {@code storage} map (immutable, like the game's copy). */
public class ClientLanguage {
    private final Map<String, String> storage = Map.copyOf(Map.of("gui.done", "Done"));

    public String getOrDefault(String key) { return storage.getOrDefault(key, key); }
}
