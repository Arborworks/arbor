package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Client side of "match the server's mods": downloads what is missing or different into
 * {@code mods-staged/<fingerprint>/}, verifying every jar's sha256 before it is kept, and writes {@code plan.json}
 * ({@code arbor-plan/1}, the layout the Arborworks pack tool uses too) and the pending slot. Nothing in
 * {@code mods/} changes here; {@link ModApply} does that at the next launch. Format: docs/mod-set-sync.md, section 4.
 */
final class ModStage {
    static final String PLAN_FORMAT = "arbor-plan/1";
    static final String PENDING_FORMAT = "arbor-pending/1";
    static final long MAX_JAR_BYTES = 32L << 20;

    private ModStage() {}

    /** Reads at most {@code limit} bytes from {@code url}; throws IOException on any failure or when the body is longer. */
    interface Fetcher {
        byte[] fetch(String url, long limit) throws IOException;
    }

    /** Where the downloads come from: {@code http} is the server's line (a URL, or {@code :port} on {@code host}). */
    static List<String> urls(ModSet.Entry e, String http, String host) {
        List<String> urls = new ArrayList<>();
        if (!e.url().isEmpty()) {
            urls.add(e.url());
        }
        String base = "";
        if (http.startsWith(":") && !host.isEmpty()) {
            base = "http://" + (host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host) + http;
        } else if (ModSync.validUrl(http)) {
            base = http;
        }
        if (!base.isEmpty()) {
            urls.add((base.endsWith("/") ? base : base + "/") + "mods/" + e.sha256() + ".jar");
        }
        return urls;
    }

    /** One planned file. */
    record Add(String id, String version, String sha256, String file) {}

    record Plan(String pack, String version, String fingerprint, boolean matchExactly, List<Add> add, List<String> moveAside) {
        String toJson() {
            StringBuilder b = new StringBuilder("{\"format\": ").append(q(PLAN_FORMAT));
            b.append(", \"pack\": ").append(q(pack)).append(", \"version\": ").append(q(version));
            b.append(", \"fingerprint\": ").append(q(fingerprint)).append(", \"match_exactly\": ").append(matchExactly);
            b.append(", \"add\": [");
            for (int i = 0; i < add.size(); i++) {
                Add a = add.get(i);
                b.append(i == 0 ? "" : ", ").append("{\"id\": ").append(q(a.id())).append(", \"version\": ").append(q(a.version()))
                        .append(", \"sha256\": ").append(q(a.sha256())).append(", \"file\": ").append(q(a.file())).append('}');
            }
            b.append("], \"move_aside\": [");
            for (int i = 0; i < moveAside.size(); i++) {
                b.append(i == 0 ? "" : ", ").append(q(moveAside.get(i)));
            }
            return b.append("]}\n").toString();
        }

        @SuppressWarnings("unchecked")
        static Plan parse(String text) {
            Object root = Json.parse(text);
            if (!(root instanceof java.util.Map<?, ?> m) || !PLAN_FORMAT.equals(m.get("format"))) {
                throw new IllegalArgumentException("not an " + PLAN_FORMAT + " plan");
            }
            List<Add> add = new ArrayList<>();
            for (Object o : (List<Object>) m.get("add")) {
                java.util.Map<String, Object> a = (java.util.Map<String, Object>) o;
                add.add(new Add(str(a.get("id")), str(a.get("version")), str(a.get("sha256")), safeName(str(a.get("file")))));
            }
            List<String> aside = new ArrayList<>();
            for (Object o : (List<Object>) m.get("move_aside")) {
                aside.add(safeName(str(o)));
            }
            return new Plan(str(m.get("pack")), str(m.get("version")), str(m.get("fingerprint")),
                    Boolean.TRUE.equals(m.get("match_exactly")), List.copyOf(add), List.copyOf(aside));
        }
    }

    private static String str(Object o) {
        if (!(o instanceof String s)) {
            throw new IllegalArgumentException("a plan field is not text");
        }
        return s;
    }

    /** A plain file name: no separators, no {@code ..}, not hidden: a plan can never reach outside the folders. */
    static String safeName(String name) {
        if (name.isEmpty() || name.length() > 200 || name.contains("/") || name.contains("\\") || name.contains("\0")
                || name.startsWith(".")) {
            throw new IllegalArgumentException("unsafe file name in a plan: " + name);
        }
        return name;
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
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

    /** Thrown when a download or a hash check fails: nothing was applied, nothing in {@code mods/} changed. */
    static final class StageException extends IOException {
        private static final long serialVersionUID = 1L;

        StageException(String message) {
            super(message);
        }
    }

    /**
     * Stages {@code diff} (the server's set against this client's): downloads each missing or different jar, writes the plan
     * and the pending slot. {@code matchExactly} also moves the extra jars aside. {@code progress} gets one plain line per step.
     * Returns the plan; throws {@link StageException} on the first failure (staged files stay for a retry; no plan is written).
     */
    static Plan stage(Path gameDir, ModSet.Message server, ModSet.Diff diff, boolean matchExactly, String host, Fetcher fetcher,
                      Consumer<String> progress) throws IOException {
        Path folder = gameDir.resolve("mods-staged").resolve(server.fingerprint());
        Files.createDirectories(folder);
        List<ModSet.Entry> need = new ArrayList<>(diff.missing());
        diff.different().forEach(c -> need.add(c.server()));
        need.sort(ModSet.ORDER);
        TreeSet<String> aside = new TreeSet<>();
        diff.different().forEach(c -> addAside(aside, c.client()));
        if (matchExactly) {
            diff.extra().forEach(e -> addAside(aside, e));
        }
        List<Add> add = new ArrayList<>();
        int n = 0;
        for (ModSet.Entry e : need) {
            n++;
            String name = safeName(e.installName());
            Path dest = folder.resolve(name);
            if (Files.isRegularFile(dest) && ModSet.fileSha256(dest).equals(e.sha256())) {
                progress.accept("(" + n + "/" + need.size() + ") " + e.id() + " " + e.version() + " is already downloaded");
            } else {
                progress.accept("(" + n + "/" + need.size() + ") downloading " + e.id() + " " + e.version());
                download(e, urls(e, server.http(), host), dest, fetcher);
            }
            add.add(new Add(e.id(), e.version(), e.sha256(), name));
        }
        Plan plan = new Plan("", "", server.fingerprint(), matchExactly, List.copyOf(add), List.copyOf(aside));
        writeAtomic(folder.resolve("plan.json"), plan.toJson());
        writeAtomic(gameDir.resolve("mods-staged").resolve("pending.json"),
                "{\"format\": " + q(PENDING_FORMAT) + ", \"fingerprint\": " + q(server.fingerprint()) + "}\n");
        progress.accept("staged " + add.size() + " mod(s) in mods-staged/" + server.fingerprint() + "/");
        return plan;
    }

    private static void addAside(TreeSet<String> aside, ModSet.Entry client) {
        if (!client.file().isEmpty()) {
            aside.add(client.file());
        }
    }

    private static void download(ModSet.Entry e, List<String> urls, Path dest, Fetcher fetcher) throws IOException {
        if (urls.isEmpty()) {
            throw new StageException(e.id() + ": the server gave no place to download it from");
        }
        long limit = e.size() > 0 ? Math.min(e.size(), MAX_JAR_BYTES) : MAX_JAR_BYTES;
        String last = "";
        for (String url : urls) {
            try {
                byte[] bytes = fetcher.fetch(url, limit + 1);
                if (bytes.length > limit) {
                    last = url + ": longer than the " + limit + " bytes the server listed";
                } else if (e.size() > 0 && bytes.length != e.size()) {
                    last = url + ": " + bytes.length + " bytes, the server listed " + e.size();
                } else if (!ModSet.sha256(bytes).equals(e.sha256())) {
                    last = url + ": the file does not match its hash; it was thrown away";
                } else {
                    Path tmp = Files.createTempFile(dest.getParent(), ".dl-", ".part");
                    try {
                        Files.write(tmp, bytes);
                        Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } finally {
                        Files.deleteIfExists(tmp);
                    }
                    return;
                }
            } catch (IOException ex) {
                last = url + ": " + ex.getMessage();
            }
        }
        throw new StageException(e.id() + " could not be downloaded (" + last + ")");
    }

    static void writeAtomic(Path file, String text) throws IOException {
        Path tmp = Files.createTempFile(file.getParent(), ".w-", ".part");
        try {
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * The real fetcher: java.net.http, 15 s to connect and 60 s overall. Redirects are followed (to other hosts too, and from
     * http to https, never from https to http). A redirect cannot change what is kept: the body must match the listed hash and size.
     */
    static Fetcher httpFetcher() {
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(15))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build();
        return (url, limit) -> {
            try {
                java.net.http.HttpResponse<java.io.InputStream> r = client.send(
                        java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).timeout(java.time.Duration.ofSeconds(60)).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofInputStream());
                try (java.io.InputStream in = r.body()) {
                    if (r.statusCode() != 200) {
                        throw new IOException("HTTP " + r.statusCode());
                    }
                    return in.readNBytes((int) Math.min(limit, Integer.MAX_VALUE - 8));
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            } catch (IllegalArgumentException bad) {
                throw new IOException("bad address");
            }
        };
    }
}
