package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.DataStore;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A {@link DataStore} in one .properties file (sorted keys, UTF-8). Loaded on first use; every
 * change is written to {@code <file>.tmp} and then renamed over the file, so a crash leaves either
 * the old or the new file, never half of one. Never touches the game's own save files.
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
    public synchronized Set<String> keys() {
        return Collections.unmodifiableSet(new TreeSet<>(values().keySet()));
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            StringWriter out = new StringWriter();
            out.write("# mc-lathe mod data; written by the mod, safe to delete with the mod\n");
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
