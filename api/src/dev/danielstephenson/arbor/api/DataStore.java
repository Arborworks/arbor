package dev.danielstephenson.arbor.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Small persistent key/value data for a mod, kept in a side file next to the server
 * ({@code arbor-data/<mod id>/...}), never inside the game's own save files: removing the mod
 * leaves the world untouched. Every change is written to disk at once: to a temporary file, forced to disk,
 * then an atomic rename (and the folder is forced where the platform allows), so a crash or a power loss leaves
 * either the old or the new file, never half of one.
 *
 * <p>Failure: a change is saved first and only then becomes what {@link #get} returns. If the save throws
 * (disk full, no permission) the call throws an unchecked exception and the store is exactly as it was, in memory
 * and on disk, so a caller that sees the exception knows nothing changed. Every call is synchronized, so a store
 * may be used from any thread; the data of one mod id lives in its own folder.
 *
 * <p>The files sit next to {@code mods/}, not inside the world folder: <b>back up {@code arbor-data/} together
 * with the world</b>, or restoring the world leaves the mods' data (purses, claims, records) out of step with it.
 *
 * @since 0.1.0
 */
public interface DataStore {
    /** The value for the key, or empty when the key is not present (including after it was set to null). */
    Optional<String> get(String key);

    /** The value for the key, or {@code fallback} when it is not present. */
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
