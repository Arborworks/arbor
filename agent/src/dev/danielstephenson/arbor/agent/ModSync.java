package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Mod-set sync state of one side (docs/mod-set-sync.md). Server: the {@code client-mods/} folder is the set a
 * client is expected to run, {@code config/arbor-modsync.properties} says how strict the server is. Client: the
 * game's {@code mods/} folder is the set, and the server's last message is kept for the Mods screen. Pure
 * apart from the folder reads; no game types.
 */
final class ModSync {
    enum Policy {
        ALLOW, WARN, REQUIRE;

        String wire() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Policy of(String s, Policy fallback) {
            for (Policy p : values()) {
                if (p.wire().equals(s == null ? "" : s.trim().toLowerCase(Locale.ROOT))) {
                    return p;
                }
            }
            return fallback;
        }
    }

    static final String CONFIG_FILE = "arbor-modsync.properties";
    static final String SERVER_FOLDER = "client-mods";

    private final Side side;
    private final Path setDir;
    private final Path configFile;
    private final Path modsDir;
    /** Client: what the launch-time apply did (empty when nothing was pending). */
    private volatile String applyNote = "";
    /** Hash cache by path, size and modification time, so a join does not re-read every jar. */
    private final java.util.Set<String> reported = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final ModSet.Cache cache = new ModSet.Cache();
    private volatile Policy policy = Policy.WARN;
    private volatile long graceTicks = 200;
    private volatile int httpPort;
    private volatile String httpBind = "0.0.0.0";
    private volatile String httpPublic = "";
    private volatile java.util.Map<String, String> urls = java.util.Map.of();
    private volatile ModSyncHttp http;
    /** Client: the server's last message (kept after leaving, for the fix screen); the diff against our set. */
    private volatile ModSet.Message lastServer;
    private volatile ModSet.Diff lastDiff;

    ModSync(Side side, Path modsDir) {
        this.side = side;
        Path base = modsDir.toAbsolutePath().normalize();
        this.modsDir = base;
        this.setDir = side == Side.SERVER ? base.resolveSibling(SERVER_FOLDER) : base;
        this.configFile = base.resolveSibling("config").resolve(CONFIG_FILE);
        readConfig();
    }

    Path modsDir() {
        return modsDir;
    }

    /** The game directory: the folder that holds {@code mods/}, {@code mods-staged/} and {@code config/}. */
    Path gameDir() {
        return modsDir.getParent();
    }

    private volatile String serverHost = "";

    /** Client: the host the player joined (without a port), for the server's {@code http :<port>} download line. */
    String serverHost() {
        return serverHost;
    }

    void serverHost(String host) {
        this.serverHost = host == null ? "" : host;
    }

    /** Client, premain: applies a staged set (or rolls back one that never started) before any mod loads. */
    void applyAtLaunch() {
        if (side != Side.CLIENT) {
            return;
        }
        ModApply.Result r = ModApply.atLaunch(modsDir, ModLoader::log);
        if (r.outcome() != ModApply.Outcome.NOTHING_PENDING) {
            applyNote = r.message();
            ModLoader.log("modsync: " + r.outcome().name().toLowerCase(Locale.ROOT).replace('_', '-') + ": " + r.message());
        }
    }

    String applyNote() {
        return applyNote;
    }

    /** Client, title screen reached: the set applied at this launch (if any) is confirmed. */
    void confirmApplied() {
        if (side == Side.CLIENT && ModApply.confirm(modsDir)) {
            ModLoader.log("modsync: the new mod set started fine (confirmed)");
        }
    }

    Side side() {
        return side;
    }

    Path setDir() {
        return setDir;
    }

    Policy policy() {
        return policy;
    }

    /** Ticks a joining player gets to answer (and to be fixed) before {@code require} removes it. */
    long graceTicks() {
        return Long.getLong("arbor.modsync.grace-ticks", graceTicks);
    }

    private void readConfig() {
        if (!Files.isRegularFile(configFile)) {
            return;
        }
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(configFile, StandardCharsets.UTF_8)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            ModLoader.log("modsync: cannot read " + configFile + " (" + e.getMessage() + "); using the defaults");
            return;
        }
        String word = p.getProperty("policy");
        policy = Policy.of(word, Policy.WARN);
        if (word != null && Policy.of(word, null) == null) {
            ModLoader.log("modsync: policy \"" + word.trim() + "\" is not allow, warn or require; using warn");
        }
        String port = p.getProperty("http-port");
        if (port != null) {
            try {
                int n = Integer.parseInt(port.trim());
                if (n < 0 || n > 65535) {
                    throw new NumberFormatException();
                }
                httpPort = n;
            } catch (NumberFormatException e) {
                ModLoader.log("modsync: http-port \"" + port.trim() + "\" is not a port number; the download endpoint stays off");
            }
        }
        httpBind = p.getProperty("http-bind", httpBind).trim();
        String pub = p.getProperty("http-public", "").trim();
        if (!pub.isEmpty() && !validUrl(pub) && !pub.matches(":[0-9]{1,5}")) {
            ModLoader.log("modsync: http-public \"" + pub + "\" is not an http(s) URL or :port; ignored");
            pub = "";
        }
        httpPublic = pub;
        java.util.Map<String, String> mirrors = new java.util.TreeMap<>();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith("url.")) {
                String url = p.getProperty(key).trim();
                if (validUrl(url)) {
                    mirrors.put(key.substring(4), url);
                } else {
                    ModLoader.log("modsync: " + key + " is not an http(s) URL without spaces; ignored");
                }
            }
        }
        urls = java.util.Map.copyOf(mirrors);
        String grace = p.getProperty("grace-seconds");
        if (grace != null) {
            try {
                graceTicks = Math.max(0, Math.min(3600, Long.parseLong(grace.trim()))) * 20;
            } catch (NumberFormatException e) {
                ModLoader.log("modsync: grace-seconds \"" + grace.trim() + "\" is not a number; using 10");
            }
        }
    }

    static boolean validUrl(String u) {
        return u.length() <= 300 && u.matches("https?://[^\\s]+");
    }

    /** Server: starts the download endpoint when {@code http-port} is set; returns the port, or -1 when it stays off. */
    int startHttp() {
        if (side != Side.SERVER || httpPort == 0 || http != null) {
            return http == null ? -1 : http.port();
        }
        try {
            ModSyncHttp h = new ModSyncHttp(httpBind, httpPort, setDir, this::local,
                    this::serverMessage, System::currentTimeMillis);
            h.start();
            http = h;
            ModLoader.log("modsync: serving " + local().size() + " client mod(s) at http://" + httpBind + ":" + h.port() + "/modset.txt");
            return h.port();
        } catch (IOException | RuntimeException e) {
            ModLoader.log("modsync: could not start the download endpoint on " + httpBind + ":" + httpPort + ": " + e);
            return -1;
        }
    }

    void stopHttp() {
        ModSyncHttp h = http;
        http = null;
        if (h != null) {
            h.stop();
        }
    }

    /** The entries of this side's set (hashes cached while the files are unchanged). */
    List<ModSet.Entry> local() {
        return ModSet.scan(setDir, line -> {
            if (reported.add(line)) {
                ModLoader.log("modsync: " + line); // once per problem, not on every join
            }
        }, cache);
    }

    String fingerprint() {
        return ModSet.fingerprint(local());
    }

    /** Server: the message sent to each joining Arbor player. */
    String serverMessage() {
        ModSyncHttp h = http;
        String base = !httpPublic.isEmpty() ? httpPublic : h != null ? ":" + h.port() : "";
        List<ModSet.Entry> withUrls = local().stream().map(e -> urls.containsKey(e.id())
                ? new ModSet.Entry(e.id(), e.version(), e.sha256(), e.size(), urls.get(e.id()), e.file()) : e).toList();
        return ModSet.encodeServer(withUrls, policy.wire(), base);
    }

    /** Client: the reply to a server's message. */
    String clientReply() {
        return ModSet.encodeClient(local());
    }

    /** Server: what a client's reply means. {@code reply} may be {@code truncated} (then only the codes are compared). */
    Verdict judge(ModSet.Message reply) {
        List<ModSet.Entry> mine = local();
        String fp = ModSet.fingerprint(mine);
        if (reply.fingerprint().equals(fp)) {
            return new Verdict(true, false, "same mods (fp " + fp + ")", "same mods");
        }
        if (reply.truncated()) {
            return new Verdict(false, true, "different mod set (fp " + reply.fingerprint() + ", server " + fp
                    + "; the client sent no list)", "different mod set (the list was too long to compare)");
        }
        ModSet.Diff d = ModSet.diff(mine, reply.mods());
        return new Verdict(false, d.blocks(), d.summary() + " (fp " + reply.fingerprint() + ", server " + fp + ")", d.summary());
    }

    /** {@code blocks}: missing or different mods (the policy decides whether that matters). */
    record Verdict(boolean same, boolean blocks, String text, String summary) {}

    /** Client: the server's message arrived; keeps it and returns the diff of the server's set against ours. */
    ModSet.Diff serverMessage(ModSet.Message m) {
        lastServer = m;
        lastDiff = ModSet.diff(m.mods(), local());
        return lastDiff;
    }

    ModSet.Message lastServer() {
        return lastServer;
    }

    ModSet.Diff lastDiff() {
        return lastDiff;
    }
}
