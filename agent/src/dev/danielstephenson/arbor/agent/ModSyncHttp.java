package dev.danielstephenson.arbor.agent;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The server's own download endpoint for its client mod set (docs/mod-set-sync.md, section 5): {@code GET /modset.txt}
 * (the {@code arbor/modset} message) and {@code GET /mods/<sha256>.jar} (a jar of the set, by hash). Nothing else is
 * served and no path is built from request text: a hash is looked up in the current set, so a request can only name
 * a file the owner put in {@code client-mods/}. Each client address gets {@value #RATE_PER_MINUTE} requests a minute.
 */
final class ModSyncHttp {
    static final int RATE_PER_MINUTE = 60;
    private static final java.util.regex.Pattern JAR = java.util.regex.Pattern.compile("/mods/([0-9a-f]{64})\\.jar");

    private final HttpServer server;
    private final Supplier<List<ModSet.Entry>> set;
    private final Supplier<String> message;
    private final Path dir;
    private final LongSupplier clock;
    private final Map<String, long[]> windows = new ConcurrentHashMap<>();
    private volatile long jarsServed;

    /** Binds {@code bind}:{@code port} (0 picks a free port); {@code set} and {@code message} are read per request. */
    ModSyncHttp(String bind, int port, Path dir, Supplier<List<ModSet.Entry>> set, Supplier<String> message,
                LongSupplier clock) throws IOException {
        this.dir = dir;
        this.set = set;
        this.message = message;
        this.clock = clock;
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(bind), port), 16);
        server.createContext("/", this::handle);
        server.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "arbor-modsync-http");
            t.setDaemon(true);
            return t;
        }));
    }

    void start() {
        server.start();
    }

    void stop() {
        server.stop(0);
    }

    int port() {
        return server.getAddress().getPort();
    }

    long jarsServed() {
        return jarsServed;
    }

    private boolean allowed(String client) {
        long minute = clock.getAsLong() / 60_000;
        long[] w = windows.compute(client, (k, old) -> {
            if (old == null || old[0] != minute) {
                return new long[] {minute, 1};
            }
            old[1]++;
            return old;
        });
        if (windows.size() > 4096) {
            windows.entrySet().removeIf(e -> e.getValue()[0] != minute);
        }
        return w[1] <= RATE_PER_MINUTE;
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            String client = x.getRemoteAddress().getAddress().getHostAddress();
            if (!x.getRequestMethod().equals("GET")) {
                reply(x, 405, "text/plain", "GET only\n".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (!allowed(client)) {
                x.getResponseHeaders().set("Retry-After", "60");
                reply(x, 429, "text/plain", "too many requests\n".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String path = x.getRequestURI().getRawPath();
            if (path.equals("/modset.txt")) {
                reply(x, 200, "text/plain; charset=utf-8", message.get().getBytes(StandardCharsets.UTF_8));
                return;
            }
            java.util.regex.Matcher m = JAR.matcher(path);
            if (m.matches()) {
                for (ModSet.Entry e : set.get()) {
                    if (e.sha256().equals(m.group(1))) {
                        Path file = jarOf(e);
                        if (file != null) {
                            byte[] bytes = Files.readAllBytes(file);
                            if (ModSet.sha256(bytes).equals(e.sha256())) { // changed on disk since the scan: do not serve it
                                jarsServed++;
                                ModLoader.log("modsync: served " + e.id() + " " + e.version() + " (" + bytes.length + " bytes) to " + client);
                                reply(x, 200, "application/java-archive", bytes);
                                return;
                            }
                        }
                    }
                }
            }
            reply(x, 404, "text/plain", "not found\n".getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            ModLoader.log("modsync: http request failed: " + e);
        }
    }

    /** The jar file of an entry: found by listing the folder (the hash decides, never the request). */
    private Path jarOf(ModSet.Entry e) throws IOException {
        try (var files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList()) {
                if (Files.size(f) == e.size() && ModSet.fileSha256(f).equals(e.sha256())) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void reply(HttpExchange x, int code, String type, byte[] body) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(code, body.length);
        try (OutputStream out = x.getResponseBody()) {
            out.write(body);
        }
    }
}
