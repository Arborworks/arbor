package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.VirtualBlockRecord;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The identity records of one mod's virtual blocks (design A0, docs/design-registries.md section 5), kept beside the
 * world in {@code arbor-data/<mod>/blocks/<dimension>/r.<rx>.<rz>.json} (a region is 512 x 512 blocks), never in the
 * world. A region file is rewritten as a whole to {@code <file>.tmp}, fsynced, then renamed over the old one, so a
 * crash (kill -9 included) leaves the old or the new file, never half of one. An unreadable region file is renamed
 * to {@code .bad-<millis>} and reported, never deleted; a record of an id the mod no longer defines is kept as it is.
 * Server thread only (not synchronized).
 */
final class VirtualBlockStore {
    static final int FORMAT = 1;
    private static final int REGION_BLOCKS = 512;
    private static final Pattern FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.json");

    private record Region(String dimension, int rx, int rz) {
        String fileName() {
            return "r." + rx + "." + rz + ".json";
        }
    }

    private record Key(String dimension, int x, int y, int z) {}

    private final Path dir;
    private final String modId;
    private final ModLogger log;
    private final Map<Region, Map<Key, VirtualBlockRecord>> regions = new LinkedHashMap<>();
    private final Set<Region> dirty = new HashSet<>();
    private int count;

    VirtualBlockStore(Path dir, String modId, ModLogger log) {
        this.dir = dir;
        this.modId = modId;
        this.log = log;
    }

    private static Region regionOf(String dimension, int x, int z) {
        return new Region(dimension, Math.floorDiv(x, REGION_BLOCKS), Math.floorDiv(z, REGION_BLOCKS));
    }

    private static String dimensionDir(String dimension) {
        return dimension.replace(':', '_').replaceAll("[^a-z0-9_.-]", "_");
    }

    int size() {
        return count;
    }

    boolean isDirty() {
        return !dirty.isEmpty();
    }

    VirtualBlockRecord get(String dimension, int x, int y, int z) {
        Map<Key, VirtualBlockRecord> m = regions.get(regionOf(dimension, x, z));
        return m == null ? null : m.get(new Key(dimension, x, y, z));
    }

    /** Adds or replaces the record at its position. */
    void put(VirtualBlockRecord r) {
        Region reg = regionOf(r.dimension(), r.x(), r.z());
        Map<Key, VirtualBlockRecord> m = regions.computeIfAbsent(reg, k -> new LinkedHashMap<>());
        if (m.put(new Key(r.dimension(), r.x(), r.y(), r.z()), r) == null) {
            count++;
        }
        dirty.add(reg);
    }

    /** Removes the record at a position; false when there was none. */
    boolean remove(String dimension, int x, int y, int z) {
        Region reg = regionOf(dimension, x, z);
        Map<Key, VirtualBlockRecord> m = regions.get(reg);
        if (m == null || m.remove(new Key(dimension, x, y, z)) == null) {
            return false;
        }
        count--;
        dirty.add(reg);
        return true;
    }

    List<VirtualBlockRecord> all() {
        List<VirtualBlockRecord> out = new ArrayList<>(count);
        regions.values().forEach(m -> out.addAll(m.values()));
        return out;
    }

    // ---- reading ----

    /** Reads every region file. Returns the number of bad records skipped. */
    int load() {
        regions.clear();
        dirty.clear();
        count = 0;
        int bad = 0;
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (var dims = Files.list(dir)) {
            for (Path d : dims.filter(Files::isDirectory).sorted().toList()) {
                try (var files = Files.list(d)) {
                    for (Path f : files.sorted().toList()) {
                        String name = f.getFileName().toString();
                        if (name.endsWith(".tmp")) {
                            Files.deleteIfExists(f);   // a partial write of ours: the committed file next to it is the truth
                            continue;
                        }
                        if (FILE.matcher(name).matches()) {
                            bad += loadFile(f);
                        }
                    }
                }
            }
        } catch (IOException e) {
            log.warn("could not read the virtual block records in " + dir + ": " + e);
        }
        return bad;
    }

    private int loadFile(Path f) {
        int bad = 0;
        try {
            Object root = Json.parse(Files.readString(f, StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> m) || !(m.get("blocks") instanceof List<?> list) || !(m.get("dimension") instanceof String dim)) {
                throw new IllegalArgumentException("not a virtual block records file");
            }
            if (m.get("format") instanceof Long v && v > FORMAT) {
                throw new IllegalArgumentException("written by a newer Arbor (format " + v + ")");
            }
            for (Object o : list) {
                if (o instanceof Map<?, ?> e && e.get("id") instanceof String id && e.get("state") instanceof String st
                        && e.get("x") instanceof Long x && e.get("y") instanceof Long y && e.get("z") instanceof Long z
                        && id.startsWith(modId + ":") && Math.abs(x) < 30_000_001 && Math.abs(z) < 30_000_001 && Math.abs(y) < 4096) {
                    put(new VirtualBlockRecord(id, dim, (int) (long) x, (int) (long) y, (int) (long) z, st));
                } else {
                    bad++;
                }
            }
        } catch (IOException | RuntimeException e) {
            Path kept = f.resolveSibling(f.getFileName() + ".bad-" + System.currentTimeMillis());
            try {
                Files.move(f, kept);
            } catch (IOException ignored) {
                kept = f;
            }
            log.warn("unreadable virtual block records " + f + " (" + e.getMessage() + "); kept as " + kept.getFileName()
                    + ", its blocks are plain stand-ins until placed again");
        }
        dirty.clear();   // loading is not a change
        if (bad > 0) {
            log.warn(bad + " bad record(s) skipped in " + f.getFileName());
        }
        return bad;
    }

    // ---- writing ----

    /** Writes every changed region file (temp, fsync, atomic rename). Returns false if one failed (it stays dirty). */
    boolean flush() {
        boolean ok = true;
        for (Region reg : new ArrayList<>(dirty)) {
            try {
                write(reg);
                dirty.remove(reg);
            } catch (IOException | RuntimeException e) {
                ok = false;
                log.warn("could not save virtual block records " + dir.resolve(dimensionDir(reg.dimension())).resolve(reg.fileName()) + ": " + e);
            }
        }
        return ok;
    }

    private void write(Region reg) throws IOException {
        Path d = dir.resolve(dimensionDir(reg.dimension()));
        Path file = d.resolve(reg.fileName());
        Map<Key, VirtualBlockRecord> m = regions.get(reg);
        if (m == null || m.isEmpty()) {
            regions.remove(reg);
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(d);
        byte[] bytes = render(reg.dimension(), reg.rx(), reg.rz(), m.values()).getBytes(StandardCharsets.UTF_8);
        Path tmp = d.resolve(reg.fileName() + ".tmp");
        try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buf = ByteBuffer.wrap(bytes);
            while (buf.hasRemaining()) {
                ch.write(buf);
            }
            ch.force(true);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String render(String dimension, int rx, int rz, Iterable<VirtualBlockRecord> records) {
        Map<String, VirtualBlockRecord> sorted = new TreeMap<>();
        for (VirtualBlockRecord r : records) {
            sorted.put(String.format("%09d.%05d.%09d", r.x() + 100_000_000L, r.y() + 10_000L, r.z() + 100_000_000L), r);
        }
        StringBuilder b = new StringBuilder("{\n  \"format\": ").append(FORMAT).append(",\n  \"dimension\": ").append(quote(dimension))
                .append(",\n  \"region\": [").append(rx).append(", ").append(rz).append("],\n  \"blocks\": [");
        boolean first = true;
        for (VirtualBlockRecord r : sorted.values()) {
            b.append(first ? "\n" : ",\n").append("    {\"x\": ").append(r.x()).append(", \"y\": ").append(r.y()).append(", \"z\": ")
                    .append(r.z()).append(", \"id\": ").append(quote(r.id())).append(", \"state\": ").append(quote(r.state())).append('}');
            first = false;
        }
        return b.append(first ? "]\n}\n" : "\n  ]\n}\n").toString();
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
                }
            }
        }
        return b.append('"').toString();
    }

    // ---- state matching ----

    /**
     * Whether the world's state {@code actual} still is the recorded stand-in: same block, and every property the
     * record has equals the world's, except the ignored ones. States are vanilla strings: {@code id[a=b,c=d]}.
     */
    static boolean matches(String recorded, String actual, List<String> ignored) {
        if (!blockOf(recorded).equals(blockOf(actual))) {
            return false;
        }
        Map<String, String> want = props(recorded);
        Map<String, String> have = props(actual);
        for (var e : want.entrySet()) {
            if (!ignored.contains(e.getKey()) && !e.getValue().equals(have.get(e.getKey()))) {
                return false;
            }
        }
        return true;
    }

    static String blockOf(String state) {
        int b = state.indexOf('[');
        return b < 0 ? state : state.substring(0, b);
    }

    static Map<String, String> props(String state) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = Pattern.compile("\\[(.*)]$").matcher(state);
        if (m.find() && !m.group(1).isEmpty()) {
            for (String kv : m.group(1).split(",")) {
                int eq = kv.indexOf('=');
                if (eq > 0) {
                    out.put(kv.substring(0, eq), kv.substring(eq + 1));
                }
            }
        }
        return out;
    }
}
