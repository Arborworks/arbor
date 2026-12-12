package dev.danielstephenson.arbor.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Small persistent key/value data for a mod, kept in a side file next to the server
 * ({@code arbor-data/<mod id>/...}), never inside the game's own save files: removing the mod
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

    /**
     * Sets several keys in one save: after a crash either every change is on disk or none is. A null value
     * removes its key. Use it when keys must change together (a counter and the record it numbers).
     * The default implementation (for test doubles) calls {@link #set} per key and is not atomic; the stores
     * Arbor hands out are.
     */
    default void setAll(Map<String, String> changes) {
        changes.forEach(this::set);
    }

    /**
     * Removes several keys in one save (atomic like {@link #setAll}). Keys that are not present are ignored.
     */
    default void removeAll(Collection<String> keys) {
        keys.forEach(this::remove);
    }
}
