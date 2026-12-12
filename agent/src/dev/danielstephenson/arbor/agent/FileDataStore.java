package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.DataStore;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A {@link DataStore} in one .properties file (sorted keys, UTF-8). Loaded on first use; every
 * change is written to {@code <file>.tmp} and then renamed over the file, so a crash leaves either
 * the old or the new file, never half of one. {@link #setAll} and {@link #removeAll} are one such save.
 * A store that becomes empty deletes its file. Never touches the game's own save files.
 */
final class FileDataStore implements DataStore {
    private final Path file;
    private TreeMap<String, String> values;

    FileDataStore(Path file) {
        this.file = file;
    }

    private TreeMap<String, String> values() {
        if (values == null) {
            values = new TreeMap<>();
            if (Files.exists(file)) {
                java.util.Properties p = new java.util.Properties();
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    p.load(r);
                } catch (IOException e) {
                    throw new UncheckedIOException("could not read " + file, e);
                }
                p.stringPropertyNames().forEach(k -> values.put(k, p.getProperty(k)));
            }
        }
        return values;
    }

    @Override
    public synchronized Optional<String> get(String key) {
        return Optional.ofNullable(values().get(key));
    }

    @Override
    public synchronized void set(String key, String value) {
        if (key == null) {
            throw new IllegalArgumentException("key is null");
        }
        if (value == null) {
            remove(key);
            return;
        }
        if (!value.equals(values().put(key, value))) {
            save();
        }
    }

    @Override
    public synchronized void remove(String key) {
        if (values().remove(key) != null) {
            save();
        }
    }

    @Override
    public synchronized void setAll(Map<String, String> changes) {
        for (String k : changes.keySet()) {
            if (k == null) {
                throw new IllegalArgumentException("key is null");
            }
        }
        boolean changed = false;
        for (var e : changes.entrySet()) {
            String old = e.getValue() == null ? values().remove(e.getKey()) : values().put(e.getKey(), e.getValue());
            changed |= !java.util.Objects.equals(old, e.getValue());
        }
        if (changed) {
            save();
        }
    }

    @Override
    public synchronized void removeAll(Collection<String> keys) {
        boolean changed = false;
        for (String k : keys) {
            changed |= k != null && values().remove(k) != null;
        }
        if (changed) {
            save();
        }
    }

    /** True when the store holds at least one key (reads the file if it was not loaded yet). */
    synchronized boolean hasData() {
        return !values().isEmpty();
    }

    @Override
    public synchronized Set<String> keys() {
        return Collections.unmodifiableSet(new TreeSet<>(values().keySet()));
    }

    private void save() {
        try {
            if (values.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            StringWriter out = new StringWriter();
            out.write("# arbor mod data; written by the mod, safe to delete with the mod\n");
            for (var e : values.entrySet()) {
                java.util.Properties one = new java.util.Properties();
                one.setProperty(e.getKey(), e.getValue());
                StringWriter line = new StringWriter();
                one.store(line, null);
                // Properties.store writes a date comment first; keep only the key=value line.
                line.toString().lines().filter(l -> !l.startsWith("#")).forEach(l -> out.write(l + "\n"));
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, out.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("could not save " + file, e);
        }
    }
}
