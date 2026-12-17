package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * "This world last ran with a different mod set": one small record per world of the mod jars (file name and
 * sha256) the world was last opened with, kept in {@code arbor-data/world-mod-sets/<world>.json} next to the mods
 * folder. The record is never written into the world folder (a world stays plain vanilla data). Opening a world
 * compares the current jars with its record, tells the player or the server owner what changed, then records the
 * current set (the older record is kept as {@code <world>.previous.json}). Nothing here ever changes the mods.
 */
final class WorldModSets {
    static final String FOLDER = "world-mod-sets";

    enum Result { FIRST_RUN, SAME, CHANGED }

    /** What differs between two mod sets; file names without the {@code .jar}. */
    record Diff(List<String> added, List<String> removed, List<String> changed) {
        boolean same() {
            return added.isEmpty() && removed.isEmpty() && changed.isEmpty();
        }

        /** One plain sentence, for example "1 added (b), 1 removed (a), 1 changed (c)". */
        String describe() {
            List<String> parts = new ArrayList<>();
            part(parts, "added", added);
            part(parts, "removed", removed);
            part(parts, "changed", changed);
            return parts.isEmpty() ? "no difference" : String.join(", ", parts);
        }

        private static void part(List<String> parts, String word, List<String> names) {
            if (!names.isEmpty()) {
                parts.add(names.size() + " " + word + " (" + String.join(", ", names) + ")");
            }
        }
    }

    record Outcome(Result result, Diff diff, String recordedAt) {}

    private WorldModSets() {}

    /** Every jar in {@code modsDir} as file name (without {@code .jar}) to sha256, sorted by name. */
    static Map<String, String> scan(Path modsDir) throws IOException {
        Map<String, String> set = new TreeMap<>();
        if (!Files.isDirectory(modsDir)) {
            return set;
        }
        try (Stream<Path> files = Files.list(modsDir)) {
            for (Path p : files.filter(f -> f.getFileName().toString().endsWith(".jar")).toList()) {
                String name = p.getFileName().toString();
                set.put(name.substring(0, name.length() - 4), sha256(p));
            }
        }
        return set;
    }

    static Diff compare(Map<String, String> before, Map<String, String> now) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        new TreeMap<>(now).forEach((name, hash) -> {
            String old = before.get(name);
            if (old == null) {
                added.add(name);
            } else if (!old.equals(hash)) {
                changed.add(name);
            }
        });
        new TreeMap<>(before).keySet().stream().filter(n -> !now.containsKey(n)).forEach(removed::add);
        return new Diff(added, removed, changed);
    }

    /** A file-name-safe key for a world name (anything but letters, digits, dot, dash, underscore becomes "_"). */
    static String safeKey(String world) {
        String k = world.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("\\.{2,}", "_");
        if (k.isEmpty() || k.startsWith(".")) {
            k = "_" + k;
        }
        if (!k.equals(world)) {
            k += "-" + sha256(world.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
        }
        return k;
    }

    /**
     * Compares {@code now} with the world's record under {@code dataDir}, then records {@code now}. The first run of a
     * world only records. The previous record is kept as {@code .previous.json}.
     */
    static Outcome check(Path dataDir, String world, Map<String, String> now, Instant when) throws IOException {
        Path folder = dataDir.resolve(FOLDER);
        Files.createDirectories(folder);
        String key = safeKey(world);
        Path file = folder.resolve(key + ".json");
        Outcome outcome;
        String recordedAt = "";
        if (!Files.isRegularFile(file)) {
            outcome = new Outcome(Result.FIRST_RUN, new Diff(List.of(), List.of(), List.of()), "");
        } else {
            Map<String, Object> old = null;
            try {
                old = read(file);
            } catch (IOException | RuntimeException unreadable) {
                // A damaged record must not stop the check for ever: keep it aside and record the world afresh.
                Files.move(file, folder.resolve(key + ".unreadable.json"), StandardCopyOption.REPLACE_EXISTING);
            }
            if (old == null) {
                outcome = new Outcome(Result.FIRST_RUN, new Diff(List.of(), List.of(), List.of()), "");
            } else {
                recordedAt = String.valueOf(old.getOrDefault("recorded", ""));
                Diff diff = compare(mods(old), now);
                outcome = new Outcome(diff.same() ? Result.SAME : Result.CHANGED, diff, recordedAt);
            }
        }
        if (outcome.result() == Result.SAME) {
            return outcome;
        }
        if (outcome.result() == Result.CHANGED) {
            Files.copy(file, folder.resolve(key + ".previous.json"), StandardCopyOption.REPLACE_EXISTING);
        }
        Path tmp = folder.resolve(key + ".json.tmp");
        Files.writeString(tmp, render(world, when, now), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return outcome;
    }

    /** The warning for the log or chat, or null when there is nothing to warn about. */
    static String warning(String world, Outcome o) {
        if (o.result() != Result.CHANGED) {
            return null;
        }
        String since = o.recordedAt().isEmpty() ? "" : " (last opened " + o.recordedAt() + ")";
        return "World \"" + world + "\" last ran with a different mod set" + since + ": " + o.diff().describe()
                + ". Mod items in it stay vanilla stand-ins if their mod is gone; back the world up before playing on.";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> read(Path file) throws IOException {
        Object parsed = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
        if (!(parsed instanceof Map<?, ?> m)) {
            throw new IOException(file + " is not a JSON object");
        }
        return (Map<String, Object>) m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> mods(Map<String, Object> record) {
        Map<String, String> out = new TreeMap<>();
        if (record.get("mods") instanceof Map<?, ?> m) {
            ((Map<String, Object>) m).forEach((k, v) -> out.put(k, String.valueOf(v)));
        }
        return out;
    }

    static String render(String world, Instant when, Map<String, String> set) {
        StringBuilder b = new StringBuilder("{\n  \"schema\": 1,\n  \"world\": ").append(quote(world))
                .append(",\n  \"recorded\": ").append(quote(when.toString())).append(",\n  \"mods\": {");
        boolean first = true;
        for (Map.Entry<String, String> e : new TreeMap<>(set).entrySet()) {
            b.append(first ? "\n    " : ",\n    ").append(quote(e.getKey())).append(": ").append(quote(e.getValue()));
            first = false;
        }
        return b.append(first ? "}" : "\n  }").append("\n}\n").toString();
    }

    private static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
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

    private static String sha256(Path p) throws IOException {
        MessageDigest d = digest();
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) {
                d.update(buf, 0, n);
            }
        }
        return hex(d.digest());
    }

    private static String sha256(byte[] data) {
        return hex(digest().digest(data));
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder();
        for (byte x : bytes) {
            b.append(String.format("%02x", x));
        }
        return b.toString();
    }
}
