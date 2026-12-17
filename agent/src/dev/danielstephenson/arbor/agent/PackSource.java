package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The server's client set taken from an Arborworks/pack file instead of the {@code client-mods/} folder:
 * {@code arbor-pack.json} with its {@code arbor-pack.lock.json} (jars next to them), or a published {@code latest.json}
 * feed. Every jar is checked against the lock's sha256 and size, and the set's fingerprint against the lock's (or the
 * feed's) {@code arbor-fp1} code; anything that disagrees refuses the whole pack, never a part of it. Formats:
 * the pack repository's docs/pack-format.md; the fingerprint is docs/mod-set-sync.md, section 2.
 */
final class PackSource {
    private PackSource() {}

    /** A loaded set. {@code files} maps sha256 to the jar on disk (empty for a feed: clients use the mirror urls). */
    record Loaded(String pack, String version, String origin, List<ModSet.Entry> entries, Map<String, Path> files) {}

    /** Thrown when the pack cannot be trusted; the message says why in plain words. */
    static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;

        Refused(String message) {
            super(message);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Path file, String format) throws Refused {
        Object o;
        try {
            o = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException e) {
            throw new Refused(file.getFileName() + " cannot be read (" + e.getMessage() + ")");
        }
        return checkObject(o, file.getFileName().toString(), format);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> checkObject(Object o, String name, String format) throws Refused {
        if (!(o instanceof Map<?, ?> m) || !format.equals(m.get("format"))) {
            throw new Refused(name + " is not an " + format + " file");
        }
        return (Map<String, Object>) m;
    }

    private static String text(Map<String, Object> m, String key, String what) throws Refused {
        Object v = m.get(key);
        if (!(v instanceof String s)) {
            throw new Refused(what + " has no text field " + key);
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String key, String what) throws Refused {
        Object v = m.get(key);
        if (!(v instanceof List<?> l)) {
            throw new Refused(what + " has no list " + key);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : l) {
            if (!(o instanceof Map<?, ?> e)) {
                throw new Refused(what + ": " + key + " holds something that is not a mod entry");
            }
            out.add((Map<String, Object>) e);
        }
        return out;
    }

    private static long number(Map<String, Object> m, String key, String what) throws Refused {
        if (m.get(key) instanceof Long n) {
            return n;
        }
        throw new Refused(what + " has no number " + key);
    }

    /** A relative path inside the pack folder, or Refused. */
    private static Path inside(Path base, String relative) throws Refused {
        Path p = base.resolve(relative).normalize();
        if (relative.isEmpty() || Path.of(relative).isAbsolute() || !p.startsWith(base.normalize())) {
            throw new Refused("the file path " + relative + " leaves the pack folder");
        }
        return p;
    }

    /**
     * Reads {@code arbor-pack.json} and its lock, verifies every client jar (present, size, sha256, and the id and version in
     * the jar's own descriptor) and the lock's fingerprint. {@code cache} (may be null) remembers jar hashes while a file is unchanged.
     */
    static Loaded fromLock(Path packFile, Path lockFile, ModSet.Cache cache) throws Refused {
        Path base = packFile.toAbsolutePath().normalize().getParent();
        Map<String, Object> pack = object(packFile, "arbor-pack/1");
        Map<String, Object> lock = object(lockFile, "arbor-pack-lock/1");
        String name = text(pack, "pack", packFile.getFileName().toString());
        String version = text(pack, "version", packFile.getFileName().toString());
        if (!name.equals(text(lock, "pack", "the lock")) || !version.equals(text(lock, "version", "the lock"))) {
            throw new Refused("the lock is for " + lock.get("pack") + " " + lock.get("version") + ", the pack file is " + name + " "
                    + version + "; run `pack lock` again");
        }
        Map<String, String> mirrors = new LinkedHashMap<>();
        Map<String, String> packVersions = new LinkedHashMap<>();
        for (Map<String, Object> m : list(pack, "client", "the pack file")) {
            String id = text(m, "id", "a pack file mod");
            packVersions.put(id, text(m, "version", "the pack file mod " + id));
            if (m.get("url") instanceof String u) {
                mirrors.put(id, u);
            }
        }
        List<ModSet.Entry> entries = new ArrayList<>();
        Map<String, Path> files = new LinkedHashMap<>();
        for (Map<String, Object> m : list(lock, "client", "the lock")) {
            String id = text(m, "id", "a lock mod");
            String v = text(m, "version", "the lock mod " + id);
            String sha = text(m, "sha256", "the lock mod " + id);
            long size = number(m, "size", "the lock mod " + id);
            if (!v.equals(packVersions.get(id))) {
                throw new Refused("the lock has " + id + " " + v + ", the pack file has " + packVersions.get(id) + "; run `pack lock` again");
            }
            Path jar = inside(base, text(m, "file", "the lock mod " + id));
            if (!Files.isRegularFile(jar)) {
                throw new Refused(id + ": " + base.relativize(jar) + " is missing");
            }
            try {
                long modified = Files.getLastModifiedTime(jar).toMillis();
                String actual = null;
                ModSet.Entry hit = cache == null ? null : cache.get(jar, Files.size(jar), modified);
                if (hit != null) {
                    actual = hit.sha256();
                } else {
                    actual = ModSet.fileSha256(jar);
                    if (cache != null) {
                        cache.put(jar, Files.size(jar), modified, new ModSet.Entry("", "", actual, Files.size(jar), "", ""));
                    }
                }
                if (Files.size(jar) != size || !actual.equals(sha)) {
                    throw new Refused(id + ": " + base.relativize(jar) + " does not match the lock (the jar was rebuilt or replaced;"
                            + " the lock says " + sha.substring(0, 12) + ", the file is " + actual.substring(0, 12) + ")");
                }
                String text = ModDescriptor.read(jar);
                if (text != null) {
                    var info = ModDescriptor.parse(text);
                    if (!info.id().equals(id) || !info.version().equals(v)) {
                        throw new Refused(id + ": the jar says it is " + info.id() + " " + info.version() + ", the lock says " + id + " " + v);
                    }
                }
            } catch (IOException | IllegalArgumentException e) {
                throw new Refused(id + ": " + e.getMessage());
            }
            String url = mirrors.containsKey(id) ? mirrors.get(id) : m.get("url") instanceof String u ? u : "";
            if (!url.isEmpty() && !ModSync.validUrl(url)) {
                throw new Refused(id + ": the url is not an http(s) address without spaces");
            }
            if (!ModSet.validIdAndVersion(id, v)) {
                throw new Refused(id + " " + v + ": the id or the version has characters the mod set message does not allow");
            }
            entries.add(new ModSet.Entry(id, v, sha, size, url, jar.getFileName().toString()));
            files.put(sha, jar);
        }
        String claimed = text(lock, "client_fingerprint", "the lock");
        String actual = ModSet.fingerprint(entries);
        if (!claimed.equals(actual)) {
            throw new Refused("the lock says the client set is " + claimed + " but its mods make " + actual + "; run `pack lock` again");
        }
        return new Loaded(name, version, lockFile.getFileName().toString(), List.copyOf(entries), Map.copyOf(files));
    }

    /** Reads a published feed ({@code latest.json}, format arbor-feed/1); urls may be relative to the feed. */
    static Loaded fromFeed(String feedUrl, ModStage.Fetcher fetcher) throws Refused {
        if (!ModSync.validUrl(feedUrl)) {
            throw new Refused("pack-feed is not an http(s) address");
        }
        java.net.URI base = java.net.URI.create(feedUrl);
        Map<String, Object> feed;
        try {
            byte[] body = fetcher.fetch(feedUrl, 1 << 20);
            feed = checkObject(Json.parse(new String(body, StandardCharsets.UTF_8)), "the feed", "arbor-feed/1");
        } catch (IOException | IllegalArgumentException e) {
            throw new Refused("the feed could not be read (" + e.getMessage() + ")");
        }
        List<ModSet.Entry> entries = new ArrayList<>();
        for (Map<String, Object> m : list(feed, "mods", "the feed")) {
            String id = text(m, "id", "a feed mod");
            String url;
            try {
                url = base.resolve(text(m, "url", "the feed mod " + id)).toString();
            } catch (IllegalArgumentException e) {
                throw new Refused(id + ": the url is not an address");
            }
            if (!ModSync.validUrl(url)) {
                throw new Refused(id + ": the url is not an http(s) address without spaces");
            }
            String version = text(m, "version", "the feed mod " + id);
            if (!ModSet.validIdAndVersion(id, version)) {
                throw new Refused(id + " " + version + ": the id or the version has characters the mod set message does not allow");
            }
            entries.add(new ModSet.Entry(id, version, text(m, "sha256", "the feed mod " + id),
                    number(m, "size", "the feed mod " + id), url, ""));
        }
        for (ModSet.Entry e : entries) {
            if (!e.sha256().matches("[0-9a-f]{64}")) {
                throw new Refused(e.id() + ": the hash is not a sha256");
            }
        }
        String claimed = text(feed, "fingerprint", "the feed");
        String actual = ModSet.fingerprint(entries);
        if (!claimed.equals(actual)) {
            throw new Refused("the feed says the client set is " + claimed + " but its mods make " + actual);
        }
        return new Loaded(text(feed, "pack", "the feed"), text(feed, "version", "the feed"), feedUrl, List.copyOf(entries), Map.of());
    }
}
