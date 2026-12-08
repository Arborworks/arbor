package dev.danielstephenson.mclathe.api;

import java.util.Optional;
import java.util.Set;

/**
 * Small persistent key/value data for a mod, kept in a side file next to the server
 * ({@code mc-lathe-data/<mod id>/...}), never inside the game's own save files: removing the mod
 * leaves the world untouched. Every change is written to disk at once (write to a temporary file,
 * then an atomic rename), so it survives a crash or a restart.
 */
public interface DataStore {
    Optional<String> get(String key);

    default String get(String key, String fallback) {
        return get(key).orElse(fallback);
    }

    /** Sets and saves. A null value removes the key. */
    void set(String key, String value);

    /** Removes and saves. */
    void remove(String key);

    /** The keys present now. */
    Set<String> keys();
}
