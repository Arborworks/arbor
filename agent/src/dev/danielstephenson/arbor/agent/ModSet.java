package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModInfo;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A client mod set: its fingerprint, the {@code arbor/modset} messages and the diff between two sets. Pure
 * (no game types). The format is docs/mod-set-sync.md; the test vectors there are asserted by ModSetTest.
 */
final class ModSet {
    static final String ALGORITHM = "arbor-fp1";
    static final String HEADER = "arbor-modset 1";
    static final int MAX_MODS = 512;
    /** Most {@code mod} lines a client reply carries (the transport limit to a server is 32,767 bytes). */
    static final int MAX_CLIENT_MODS = 150;
    private static final Pattern ID = Pattern.compile("(~[A-Za-z0-9._()+-]{1,100}|[a-z0-9_-]{1,64})");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9._+-]{1,64}");
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern FP = Pattern.compile("[0-9a-f]{12}");

    private ModSet() {}

    /** One jar of a set. {@code url} (a mirror) is empty when none; {@code size} is -1 when unknown. */
    record Entry(String id, String version, String sha256, long size, String url, String file) {
        Entry(String id, String version, String sha256) {
            this(id, version, sha256, -1, "", "");
        }

        Entry(String id, String version, String sha256, long size, String url) {
            this(id, version, sha256, size, url, "");
        }

        /** The name a jar of this entry gets in {@code mods/}: {@code <id>-<version>.jar}, made safe for a file system. */
        String installName() {
            String base = (id.startsWith("~") ? id.substring(1) : id) + "-" + version;
            return base.replaceAll("[^A-Za-z0-9._+-]", "_") + ".jar";
        }

        String line() {
            return id + " " + version + " " + sha256;
        }
    }

    /** Whether an id and a version are ones {@link #parse} accepts; a server must not offer a mod its clients would refuse. */
    static boolean validIdAndVersion(String id, String version) {
        return ID.matcher(id).matches() && VERSION.matcher(version).matches();
    }

    // ---- fingerprint ----

    static final Comparator<Entry> ORDER = (a, b) -> {
        int c = compareBytes(a.id(), b.id());
        if (c == 0) {
            c = compareBytes(a.version(), b.version());
        }
        return c != 0 ? c : compareBytes(a.sha256(), b.sha256());
    };

    private static int compareBytes(String a, String b) {
        return java.util.Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** The 12-hex code of {@code entries} (any order). */
    static String fingerprint(List<Entry> entries) {
        StringBuilder text = new StringBuilder(ALGORITHM);
        entries.stream().sorted(ORDER).forEach(e -> text.append('\n').append(e.line()));
        return sha256(text.toString().getBytes(StandardCharsets.UTF_8)).substring(0, 12);
    }

    static String sha256(byte[] data) {
        return HexFormat.of().formatHex(digest().digest(data));
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- scanning a folder ----

    /**
     * The entries of the jars in {@code dir} (id and version from the descriptor, see the spec), the first jar by
     * file name winning a duplicate id. A missing folder is an empty set; an unreadable jar is reported and skipped.
     */
    static List<Entry> scan(Path dir, Consumer<String> onBad) {
        return scan(dir, onBad, null);
    }

    /** Remembers entries by path while the file's size and modification time are unchanged (hashing is the slow part). */
    static final class Cache {
        private record Stamped(long size, long modified, Entry entry) {}

        private final Map<Path, Stamped> map = new java.util.concurrent.ConcurrentHashMap<>();

        Entry get(Path p, long size, long modified) {
            Stamped s = map.get(p);
            return s != null && s.size == size && s.modified == modified ? s.entry : null;
        }

        void put(Path p, long size, long modified, Entry e) {
            map.put(p, new Stamped(size, modified, e));
        }
    }

    /** As {@link #scan(Path, Consumer)}; {@code cache} may be null. */
    static List<Entry> scan(Path dir, Consumer<String> onBad, Cache cache) {
        if (dir == null || !Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> jars;
        try (Stream<Path> files = Files.list(dir)) {
            jars = files.filter(f -> f.getFileName().toString().endsWith(".jar") && Files.isRegularFile(f)).sorted().toList();
        } catch (IOException e) {
            onBad.accept("cannot list " + dir + ": " + e.getMessage());
            return List.of();
        }
        Map<String, Entry> byId = new LinkedHashMap<>();
        for (Path jar : jars) {
            try {
                long size = Files.size(jar);
                long modified = Files.getLastModifiedTime(jar).toMillis();
                Entry e = cache == null ? null : cache.get(jar, size, modified);
                if (e == null) {
                    e = entry(jar);
                    if (cache != null) {
                        cache.put(jar, size, modified, e);
                    }
                }
                Entry previous = byId.putIfAbsent(e.id(), e);
                if (previous != null) {
                    onBad.accept(jar.getFileName() + ": duplicate id " + e.id() + " (already using another jar); left out");
                }
            } catch (IOException | RuntimeException e) {
                onBad.accept(jar.getFileName() + ": " + e.getMessage() + "; left out of the mod set");
            }
        }
        return List.copyOf(byId.values());
    }

    private static Entry entry(Path jar) throws IOException {
        String name = jar.getFileName().toString();
        String text = ModDescriptor.read(jar);
        String id = "~" + name.substring(0, name.length() - 4);
        String version = "unknown";
        if (text != null) {
            ModInfo info = ModDescriptor.parse(text);
            id = info.id();
            version = info.version();
        }
        if (!ID.matcher(id).matches()) {
            throw new IllegalArgumentException("id " + id + " cannot be listed");
        }
        if (!VERSION.matcher(version).matches()) {
            version = "unknown";
        }
        return new Entry(id, version, fileSha256(jar), Files.size(jar), "", name);
    }

    static String fileSha256(Path file) throws IOException {
        MessageDigest d = digest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) {
                d.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(d.digest());
    }

    // ---- messages ----

    /** A parsed {@code arbor/modset} message from either side. */
    record Message(String fingerprint, String policy, String http, List<Entry> mods, boolean truncated) {}

    /** The server's message. {@code http} and the entries' urls are optional (empty). */
    static String encodeServer(List<Entry> mods, String policy, String http) {
        StringBuilder b = new StringBuilder(HEADER).append('\n').append("fp ").append(fingerprint(mods)).append('\n');
        b.append("policy ").append(policy).append('\n');
        if (http != null && !http.isEmpty()) {
            b.append("http ").append(http).append('\n');
        }
        mods.stream().sorted(ORDER).limit(MAX_MODS).forEach(e -> {
            b.append("mod ").append(e.id()).append(' ').append(e.version()).append(' ').append(e.sha256()).append(' ')
                    .append(Math.max(e.size(), 0));
            if (!e.url().isEmpty()) {
                b.append(' ').append(e.url());
            }
            b.append('\n');
        });
        return b.toString();
    }

    /** The client's reply: {@code fp} and the entries, or {@code fp} and {@code truncated} when there are too many. */
    static String encodeClient(List<Entry> mods) {
        StringBuilder b = new StringBuilder(HEADER).append('\n').append("fp ").append(fingerprint(mods)).append('\n');
        if (mods.size() > MAX_CLIENT_MODS) {
            return b.append("truncated\n").toString();
        }
        mods.stream().sorted(ORDER).forEach(e -> b.append("mod ").append(e.line()).append('\n'));
        return b.toString();
    }

    /**
     * Parses either side's message; unknown record kinds and trailing fields are ignored. Throws
     * IllegalArgumentException (a short reason) for a message that is not version 1 or has a bad value.
     */
    static Message parse(String text) {
        String[] lines = text.split("\n", -1);
        if (lines.length == 0 || !lines[0].equals(HEADER)) {
            throw new IllegalArgumentException("not an " + HEADER + " message");
        }
        String fp = null;
        String policy = "";
        String http = "";
        boolean truncated = false;
        List<Entry> mods = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split(" ");
            switch (f[0]) {
                case "fp" -> {
                    if (f.length < 2 || !FP.matcher(f[1]).matches()) {
                        throw new IllegalArgumentException("bad fp");
                    }
                    fp = f[1];
                }
                case "policy" -> policy = f.length > 1 ? f[1] : "";
                case "http" -> http = f.length > 1 ? f[1] : "";
                case "truncated" -> truncated = true;
                case "mod" -> {
                    if (f.length < 4 || !ID.matcher(f[1]).matches() || !VERSION.matcher(f[2]).matches()
                            || !SHA.matcher(f[3]).matches()) {
                        throw new IllegalArgumentException("bad mod line " + (i + 1));
                    }
                    long size = -1;
                    String url = "";
                    if (f.length > 4) {
                        try {
                            size = Long.parseLong(f[4]);
                        } catch (NumberFormatException e) {
                            throw new IllegalArgumentException("bad size on mod line " + (i + 1));
                        }
                        url = f.length > 5 ? f[5] : "";
                    }
                    if (mods.size() >= MAX_MODS) {
                        throw new IllegalArgumentException("more than " + MAX_MODS + " mods");
                    }
                    mods.add(new Entry(f[1], f[2], f[3], size, url));
                }
                default -> { } // unknown record kind: ignored
            }
        }
        if (fp == null) {
            throw new IllegalArgumentException("no fp line");
        }
        Message m = new Message(fp, policy, http, List.copyOf(mods), truncated);
        if (!truncated && !mods.isEmpty() && !fingerprint(mods).equals(fp)) {
            throw new IllegalArgumentException("fp does not match the mod lines");
        }
        return m;
    }

    // ---- diff ----

    /** A mod both sets have, with different versions or hashes. */
    record Changed(Entry server, Entry client) {
        /** True when the versions are equal and only the file differs (a rebuild that kept its version). */
        boolean sameVersion() {
            return server.version().equals(client.version());
        }
    }

    /** Server set against client set, matched by id. */
    record Diff(List<Entry> same, List<Changed> different, List<Entry> missing, List<Entry> extra) {
        boolean matches() {
            return different.isEmpty() && missing.isEmpty() && extra.isEmpty();
        }

        /** Whether the client can play without a change under the {@code require} policy (extra mods never block). */
        boolean blocks() {
            return !different.isEmpty() || !missing.isEmpty();
        }

        String summary() {
            if (matches()) {
                return "same mods";
            }
            List<String> parts = new ArrayList<>();
            if (!missing.isEmpty()) {
                parts.add("missing " + ids(missing.stream().map(Entry::id).toList()));
            }
            if (!different.isEmpty()) {
                parts.add("different " + ids(different.stream().map(c -> c.server().id()).toList()));
            }
            if (!extra.isEmpty()) {
                parts.add("extra " + ids(extra.stream().map(Entry::id).toList()));
            }
            return String.join("; ", parts);
        }

        private static String ids(List<String> ids) {
            return ids.size() <= 6 ? String.join(", ", ids)
                    : String.join(", ", ids.subList(0, 6)) + " and " + (ids.size() - 6) + " more";
        }
    }

    static Diff diff(List<Entry> server, List<Entry> client) {
        Map<String, Entry> theirs = new LinkedHashMap<>();
        client.stream().sorted(ORDER).forEach(e -> theirs.putIfAbsent(e.id(), e));
        List<Entry> same = new ArrayList<>();
        List<Changed> different = new ArrayList<>();
        List<Entry> missing = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Entry s : server.stream().sorted(ORDER).toList()) {
            if (!seen.add(s.id())) {
                continue;
            }
            Entry c = theirs.get(s.id());
            if (c == null) {
                missing.add(s);
            } else if (c.version().equals(s.version()) && c.sha256().equals(s.sha256())) {
                same.add(s);
            } else {
                different.add(new Changed(s, c));
            }
        }
        List<Entry> extra = theirs.values().stream().filter(e -> !seen.contains(e.id())).toList();
        return new Diff(List.copyOf(same), List.copyOf(different), List.copyOf(missing), extra);
    }
}
