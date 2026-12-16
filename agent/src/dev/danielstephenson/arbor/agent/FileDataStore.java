package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.DataStore;
import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A {@link DataStore} in one .properties file (sorted keys, UTF-8). Loaded on first use; every
 * change is written to {@code <file>.tmp}, forced to disk, and then renamed over the file (and the folder is
 * forced too, where the platform allows), so a crash or a power loss leaves either the old or the new file,
 * never half of one. {@link #setAll} and {@link #removeAll} are one such save.
 * <p>Changes are copy-on-write: the new contents are saved first and only then become what {@link #get}
 * returns. A save that fails (disk full, no permission) throws and leaves the store exactly as it was, in
 * memory and on disk, so a caller that sees the exception knows nothing changed.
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
            // Built aside and kept only once the whole file was read: a file that cannot be read (bad bytes, a lock
            // held by a scanner) must fail every read, never become an empty store that the next write replaces it with.
            TreeMap<String, String> loaded = new TreeMap<>();
            if (Files.exists(file)) {
                java.util.Properties p = new java.util.Properties();
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    p.load(r);
                } catch (IOException | IllegalArgumentException e) {
                    throw new UncheckedIOException("could not read " + file,
                            e instanceof IOException io ? io : new IOException(e));
                }
                p.stringPropertyNames().forEach(k -> loaded.put(k, p.getProperty(k)));
            }
            values = loaded;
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
        if (!value.equals(values().get(key))) {
            TreeMap<String, String> next = new TreeMap<>(values());
            next.put(key, value);
            commit(next);
        }
    }

    @Override
    public synchronized void remove(String key) {
        if (values().containsKey(key)) {
            TreeMap<String, String> next = new TreeMap<>(values());
            next.remove(key);
            commit(next);
        }
    }

    @Override
    public synchronized void setAll(Map<String, String> changes) {
        for (String k : changes.keySet()) {
            if (k == null) {
                throw new IllegalArgumentException("key is null");
            }
        }
        TreeMap<String, String> next = new TreeMap<>(values());
        boolean changed = false;
        for (var e : changes.entrySet()) {
            String old = e.getValue() == null ? next.remove(e.getKey()) : next.put(e.getKey(), e.getValue());
            changed |= !java.util.Objects.equals(old, e.getValue());
        }
        if (changed) {
            commit(next);
        }
    }

    @Override
    public synchronized void removeAll(Collection<String> keys) {
        TreeMap<String, String> next = new TreeMap<>(values());
        boolean changed = false;
        for (String k : keys) {
            changed |= k != null && next.remove(k) != null;
        }
        if (changed) {
            commit(next);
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

    /** Saves {@code next}; only when that worked does it become the store's contents. */
    private void commit(TreeMap<String, String> next) {
        save(next);
        values = next;
    }

    private void save(TreeMap<String, String> values) {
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
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buf = ByteBuffer.wrap(out.toString().getBytes(StandardCharsets.UTF_8));
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
                ch.force(true);   // the data is on disk before the rename can be
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            forceFolder(file.getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("could not save " + file, e);
        }
    }

    /** Makes the rename itself durable on file systems that need it (Linux); a no-op where a folder cannot be opened. */
    private static void forceFolder(Path dir) {
        try (FileChannel ch = FileChannel.open(dir, StandardOpenOption.READ)) {
            ch.force(true);
        } catch (IOException | UnsupportedOperationException e) {
            // Windows cannot open a folder as a channel; NTFS journals the rename itself
        }
    }
}
