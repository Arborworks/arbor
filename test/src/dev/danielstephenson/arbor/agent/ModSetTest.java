package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.agent.ModSet.Entry;
import dev.danielstephenson.arbor.api.Side;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Mod-set fingerprint, messages, diff and the judge (docs/mod-set-sync.md; no game). */
public final class ModSetTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        vectors();
        messages();
        diffs();
        malformed();
        folders();
        http();
        packs();
        System.out.println("ModSetTest: PASS (" + checks + " checks)");
    }

    private static void eq(Object expected, Object actual, String what) {
        checks++;
        if (!expected.equals(actual)) {
            throw new AssertionError(what + ": expected " + expected + " but got " + actual);
        }
    }

    private static void yes(boolean b, String what) {
        eq(true, b, what);
    }

    private static String sha(String s) {
        return ModSet.sha256(s.getBytes(StandardCharsets.UTF_8));
    }

    private static Entry e(String id, String v, String shaOf) {
        return new Entry(id, v, sha(shaOf));
    }

    /** The five vectors of the spec's table, byte for byte. */
    private static void vectors() {
        Entry a1 = e("alpha", "1.0.0", "alpha 1.0.0");
        Entry a2 = e("alpha", "1.1.0", "alpha 1.1.0");
        Entry b = e("beta", "2.0", "beta 2.0");
        Entry l = e("~loose-jar", "unknown", "loose");
        eq("0a9273e2489a1b7e0f4ec336d8d1238459a2f6f21f5463ddfba4e181c8e85245", a1.sha256(), "A1 hash");
        eq("b5e0eee6e28efca6d6ad05d7b8a94631576037ec9e5ff6d305fe89faa0e1032e", l.sha256(), "L hash");
        eq("90a65eb4909e", ModSet.fingerprint(List.of()), "empty set");
        eq("a18462c129c7", ModSet.fingerprint(List.of(a1)), "one");
        eq("0c79a628acde", ModSet.fingerprint(List.of(b, a1)), "two, given unsorted");
        eq("0c79a628acde", ModSet.fingerprint(List.of(a1, b)), "two, sorted");
        eq("4875c995b0fa", ModSet.fingerprint(List.of(a2)), "alpha 1.1.0");
        eq("dca927328f92", ModSet.fingerprint(List.of(b, l, a1)), "with a loose jar");
    }

    private static void messages() {
        Entry a = new Entry("alpha", "1.0.0", sha("a"), 123, "https://example.test/a.jar");
        Entry b = new Entry("beta", "2.0", sha("b"), 9, "");
        String text = ModSet.encodeServer(List.of(b, a), "require", "http://127.0.0.1:1/");
        ModSet.Message m = ModSet.parse(text);
        eq(ModSet.fingerprint(List.of(a, b)), m.fingerprint(), "server message fp");
        eq("require", m.policy(), "policy");
        eq("http://127.0.0.1:1/", m.http(), "http");
        eq(List.of(a, b), m.mods(), "mods with size and url, sorted");
        ModSet.Message c = ModSet.parse(ModSet.encodeClient(List.of(b, a)));
        eq(2, c.mods().size(), "client mods");
        eq(-1L, c.mods().get(0).size(), "client entries carry no size");
        // too many entries: only the code travels
        List<Entry> many = new ArrayList<>();
        for (int i = 0; i < ModSet.MAX_CLIENT_MODS + 1; i++) {
            many.add(new Entry("m" + i, "1", sha("m" + i)));
        }
        ModSet.Message t = ModSet.parse(ModSet.encodeClient(many));
        yes(t.truncated() && t.mods().isEmpty(), "truncated client reply");
        eq(ModSet.fingerprint(many), t.fingerprint(), "truncated reply keeps the code");
        yes(ModSet.encodeClient(many).length() < 200, "truncated reply is tiny");
        // unknown records and trailing fields are ignored (the extension point)
        String future = text.replace("policy require\n", "policy require\nflair purple\n") + "mod gamma 1 " + sha("g") + " 5 u extra fields\n";
        try {
            ModSet.parse(future);
            yes(false, "a mod line the fp does not cover is refused");
        } catch (IllegalArgumentException ok) {
            checks++;
        }
        ModSet.parse(text.replace("policy require\n", "policy require\nflair purple\n"));
        checks++;
        // the biggest legal server message fits the 1 MiB limit to a client
        List<Entry> max = new ArrayList<>();
        for (int i = 0; i < ModSet.MAX_MODS; i++) {
            max.add(new Entry("mod-" + "x".repeat(50) + i, "1.2.3-beta+build", sha("m" + i), 99_999_999L, "https://example.test/" + "p".repeat(150) + i));
        }
        yes(ModSet.encodeServer(max, "warn", "").length() < Networking.MAX_TO_CLIENT, "512 mods fit one message");
    }

    private static void diffs() {
        Entry a = e("alpha", "1.0.0", "a1");
        Entry b = e("beta", "2.0", "b");
        Entry g = e("gamma", "1.0", "g");
        Entry a2 = e("alpha", "1.1.0", "a2");
        Entry bRebuilt = e("beta", "2.0", "b-rebuilt");
        ModSet.Diff same = ModSet.diff(List.of(a, b), List.of(b, a));
        yes(same.matches() && !same.blocks(), "same sets in another order");
        eq("same mods", same.summary(), "same summary");
        ModSet.Diff d = ModSet.diff(List.of(a, b, g), List.of(a2, bRebuilt, e("delta", "1", "d")));
        eq(List.of("gamma"), d.missing().stream().map(Entry::id).toList(), "missing");
        eq(List.of("delta"), d.extra().stream().map(Entry::id).toList(), "extra");
        eq(2, d.different().size(), "different");
        yes(!d.different().get(0).sameVersion(), "alpha: other version");
        yes(d.different().get(1).sameVersion(), "beta: same version, other file");
        yes(d.blocks() && !d.matches(), "blocks");
        eq("missing gamma; different alpha, beta; extra delta", d.summary(), "summary");
        // the confirm screen names every host the downloads would come from (mirror urls and the server's own endpoint)
        Entry mirrored = new Entry("gamma", "1", sha("g"), 5, "https://mirror.test/g.jar");
        ModSet.Diff needMirror = ModSet.diff(List.of(mirrored, b), List.of());
        ModSet.Message withHttp = new ModSet.Message("0123456789ab", "warn", ":25570", List.of(mirrored, b), false);
        eq(List.of("mirror.test", "play.example"), ModSyncScreen.sources(withHttp, needMirror, "play.example"), "download hosts shown");
        ModSet.Message noHttp = new ModSet.Message("0123456789ab", "warn", "", List.of(b), false);
        eq(List.of(), ModSyncScreen.sources(noHttp, ModSet.diff(List.of(b), List.of()), "play.example"), "no address: nothing listed");
        ModSet.Diff onlyExtra = ModSet.diff(List.of(a), List.of(a, g));
        yes(!onlyExtra.blocks() && !onlyExtra.matches(), "extra mods never block");
        eq("missing a, b, c, d, e, f and 2 more", ModSet.diff(
                List.of(e("a", "1", "1"), e("b", "1", "1"), e("c", "1", "1"), e("d", "1", "1"), e("e", "1", "1"),
                        e("f", "1", "1"), e("g", "1", "1"), e("h", "1", "1")), List.of()).summary(), "long summary");
    }

    private static void malformed() {
        String fp = ModSet.fingerprint(List.of());
        String[] bad = {
            "", "arbor-modset 2\nfp " + fp, "arbor-modset 1\n", "arbor-modset 1\nfp zzz\n",
            "arbor-modset 1\nfp " + fp + "\nmod UPPER 1 " + sha("x") + "\n",
            "arbor-modset 1\nfp " + fp + "\nmod a 1 notahash\n",
            "arbor-modset 1\nfp " + fp + "\nmod a 1 " + sha("x") + " big\n",
            "arbor-modset 1\nfp 000000000000\nmod a 1 " + sha("x") + "\n",
        };
        for (String s : bad) {
            try {
                ModSet.parse(s);
                yes(false, "accepted: " + s.replace("\n", "|"));
            } catch (IllegalArgumentException ok) {
                checks++;
            }
        }
    }

    private static int get(java.net.http.HttpClient c, String url, byte[][] body) throws Exception {
        java.net.http.HttpResponse<byte[]> r = c.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).build(),
                java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        body[0] = r.body();
        return r.statusCode();
    }

    /** The download endpoint: the message, a jar by hash, nothing else, and the rate limit. */
    private static void http() throws Exception {
        Path root = Files.createTempDirectory("modset-http");
        try {
            Path dir = Files.createDirectories(root.resolve("client-mods"));
            Path alpha = jar(dir, "alpha.jar", "id=alpha\nversion=1.0.0\n", "a");
            Files.writeString(root.resolve("secret.txt"), "not served");
            jar(root, "outside.jar", "id=outside\nversion=1\n", "o");
            List<Entry> set = ModSet.scan(dir, s -> { });
            long[] now = {1_000_000L};
            ModSyncHttp h = new ModSyncHttp("127.0.0.1", 0, e -> dir.resolve(e.file()), () -> ModSet.scan(dir, s -> { }),
                    () -> ModSet.encodeServer(set, "warn", ":" + 1), () -> now[0]);
            h.start();
            try {
                java.net.http.HttpClient c = java.net.http.HttpClient.newHttpClient();
                String base = "http://127.0.0.1:" + h.port();
                byte[][] body = new byte[1][];
                eq(200, get(c, base + "/modset.txt", body), "modset.txt");
                eq(ModSet.fingerprint(set), ModSet.parse(new String(body[0], StandardCharsets.UTF_8)).fingerprint(), "served message");
                eq(200, get(c, base + "/mods/" + set.get(0).sha256() + ".jar", body), "jar by hash");
                eq(Files.readAllBytes(alpha).length, body[0].length, "jar bytes");
                eq(set.get(0).sha256(), ModSet.sha256(body[0]), "jar hash matches what was asked for");
                eq(404, get(c, base + "/mods/" + sha("nope") + ".jar", body), "unknown hash");
                eq(404, get(c, base + "/mods/../secret.txt", body), "path traversal");
                eq(404, get(c, base + "/secret.txt", body), "other file");
                eq(404, get(c, base + "/mods/alpha.jar", body), "by name");
                eq(404, get(c, base + "/", body), "no listing");
                eq(1L, h.jarsServed(), "one jar served");
                int limited = 0;
                for (int i = 0; i < ModSyncHttp.RATE_PER_MINUTE + 5; i++) {
                    if (get(c, base + "/modset.txt", body) == 429) {
                        limited++;
                    }
                }
                yes(limited > 0, "rate limit answers 429 (" + limited + ")");
                now[0] += 61_000;
                eq(200, get(c, base + "/modset.txt", body), "a new minute starts a new window");
            } finally {
                h.stop();
            }
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    /** A fixed timestamp, so two jars built with the same content have the same bytes (entry times are in the file). */
    private static JarEntry stamped(String name) {
        JarEntry e = new JarEntry(name);
        e.setTime(1_700_000_000_000L);
        return e;
    }

    private static Path jar(Path dir, String file, String descriptor, String payload) throws IOException {
        Path p = dir.resolve(file);
        try (OutputStream out = Files.newOutputStream(p); JarOutputStream j = new JarOutputStream(out)) {
            if (descriptor != null) {
                j.putNextEntry(stamped("arbor-mod.properties"));
                j.write(descriptor.getBytes(StandardCharsets.UTF_8));
                j.closeEntry();
            }
            j.putNextEntry(stamped("payload.txt"));
            j.write(payload.getBytes(StandardCharsets.UTF_8));
            j.closeEntry();
        }
        return p;
    }

    /** Real jars in real folders: scanning, duplicate ids, a broken jar, the cache, the server/client folders and the judge. */
    private static void folders() throws Exception {
        Path root = Files.createTempDirectory("modset-test");
        try {
            Path mods = Files.createDirectories(root.resolve("mods"));
            Path clientMods = Files.createDirectories(root.resolve("client-mods"));
            jar(clientMods, "alpha-1.0.jar", "id=alpha\nversion=1.0.0\n", "a");
            jar(clientMods, "beta.jar", "id=beta\nversion=2.0\n", "b");
            jar(clientMods, "zz-loose.jar", null, "l");
            jar(clientMods, "zz-alpha-dup.jar", "id=alpha\nversion=9\n", "dup");
            Files.writeString(clientMods.resolve("broken.jar"), "not a zip");
            Files.writeString(clientMods.resolve("notes.txt"), "ignored");
            List<String> problems = new ArrayList<>();
            List<Entry> set = ModSet.scan(clientMods, problems::add);
            eq(List.of("alpha", "beta", "~zz-loose"), set.stream().map(Entry::id).toList(), "scanned ids");
            eq("1.0.0", set.get(0).version(), "first jar by file name wins a duplicate id");
            eq("unknown", set.get(2).version(), "no descriptor: unknown");
            eq(2, problems.size(), "a duplicate and a broken jar are reported");
            eq(ModSet.fileSha256(clientMods.resolve("beta.jar")), set.get(1).sha256(), "file hash");

            ModSync server = new ModSync(Side.SERVER, mods);
            eq(clientMods.toRealPath(), server.setDir().toRealPath(), "server set folder is client-mods/");
            ModSet.Message told = ModSet.parse(server.serverMessage());
            eq("warn", told.policy(), "default policy");
            eq(server.fingerprint(), told.fingerprint(), "message fp");

            // a client with the same jars, a rebuilt one and an extra one
            Path game = Files.createDirectories(root.resolve("game/mods"));
            jar(game, "alpha.jar", "id=alpha\nversion=1.0.0\n", "a");
            jar(game, "beta.jar", "id=beta\nversion=2.0\n", "b-rebuilt");
            jar(game, "extra.jar", "id=extra\nversion=1\n", "x");
            ModSync client = new ModSync(Side.CLIENT, game);
            ModSet.Diff diff = client.serverMessage(told);
            eq("missing ~zz-loose; different beta; extra extra", diff.summary(), "client diff");
            yes(client.lastServer() == told && client.lastDiff() == diff, "client keeps the server's message");
            ModSync.Verdict v = server.judge(ModSet.parse(client.clientReply()));
            yes(!v.same() && v.blocks(), "server judges the client: " + v.text());
            yes(v.text().startsWith("missing ~zz-loose; different beta; extra extra (fp "), "verdict text: " + v.text());

            // match the server: same code, no diff
            Files.delete(game.resolve("beta.jar"));
            Files.delete(game.resolve("extra.jar"));
            jar(game, "beta.jar", "id=beta\nversion=2.0\n", "b");
            jar(game, "zz-loose.jar", null, "l");
            ModSet.Message sameReply = ModSet.parse(client.clientReply());
            eq(server.fingerprint(), sameReply.fingerprint(), "matching client has the server's code");
            yes(server.judge(sameReply).same(), "judged same");

            // policy file
            Files.createDirectories(root.resolve("config"));
            Files.writeString(root.resolve("config/arbor-modsync.properties"), "policy=require\ngrace-seconds=5\n");
            ModSync strict = new ModSync(Side.SERVER, mods);
            eq(ModSync.Policy.REQUIRE, strict.policy(), "policy from file");
            eq(100L, strict.graceTicks(), "grace seconds in ticks");
            Files.writeString(root.resolve("config/arbor-modsync.properties"), "policy=banana\n");
            eq(ModSync.Policy.WARN, new ModSync(Side.SERVER, mods).policy(), "unknown policy falls back to warn");
            yes(new ModSync(Side.SERVER, root.resolve("nowhere/mods")).local().isEmpty(), "no client-mods folder: empty set");
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static String sizeOf(Path f) throws IOException {
        return Long.toString(Files.size(f));
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /** A pack file and its lock (and a feed): the set is taken from them, and anything that disagrees refuses the whole pack. */
    private static void packs() throws Exception {
        Path root = Files.createTempDirectory("modset-pack");
        try {
            Path pack = Files.createDirectories(root.resolve("pack"));
            Files.createDirectories(pack.resolve("mods"));
            Path a = jar(pack.resolve("mods"), "alpha.jar", "id=alpha\nversion=1.0.0\n", "a");
            Path b = jar(pack.resolve("mods"), "beta.jar", "id=beta\nversion=2.0\n", "b");
            Entry ea = ModSet.scan(pack.resolve("mods"), s -> { }).get(0);
            Entry eb = ModSet.scan(pack.resolve("mods"), s -> { }).get(1);
            String fp = ModSet.fingerprint(List.of(ea, eb));
            String packJson = "{\"format\": \"arbor-pack/1\", \"pack\": \"smp\", \"version\": \"1.2.0\", \"client\": ["
                    + "{\"id\": \"alpha\", \"version\": \"1.0.0\", \"file\": \"mods/alpha.jar\", \"url\": \"https://mirror.test/alpha.jar\"},"
                    + "{\"id\": \"beta\", \"version\": \"2.0\", \"file\": \"mods/beta.jar\"}], \"server\": []}";
            String lockJson = lock("smp", "1.2.0", ea, "mods/alpha.jar", eb, "mods/beta.jar", fp);
            write(pack.resolve("arbor-pack.json"), packJson);
            write(pack.resolve("arbor-pack.lock.json"), lockJson);
            ModSet.Cache cache = new ModSet.Cache();
            PackSource.Loaded l = PackSource.fromLock(pack.resolve("arbor-pack.json"), pack.resolve("arbor-pack.lock.json"), cache);
            eq(fp, ModSet.fingerprint(l.entries()), "pack set fingerprint equals the folder's");
            eq("https://mirror.test/alpha.jar", l.entries().get(0).url(), "the pack file's url is the mirror");
            eq(a, l.files().get(ea.sha256()), "the jar is found by hash");
            refused(pack, packJson, lockJson.replace("1.2.0", "1.1.0"), "lock is for", "version mismatch");
            refused(pack, packJson, lockJson.replace(fp, "000000000000"), "the lock says the client set is", "wrong fingerprint");
            refused(pack, packJson.replace("\"2.0\"", "\"2.1\""), lockJson, "run `pack lock` again", "stale lock");
            refused(pack, packJson, lockJson.replace("mods/beta.jar", "../beta.jar"), "leaves the pack folder", "path escape");
            refused(pack, packJson, lockJson.replace("mods/beta.jar", "mods/nope.jar"), "is missing", "missing jar");
            write(pack.resolve("arbor-pack.lock.json"), lockJson);
            // a rebuilt jar that kept its name and version: refused (the lock's hash does not match)
            Files.delete(b);
            jar(pack.resolve("mods"), "beta.jar", "id=beta\nversion=2.0\n", "b rebuilt");
            try {
                PackSource.fromLock(pack.resolve("arbor-pack.json"), pack.resolve("arbor-pack.lock.json"), cache);
                yes(false, "a rebuilt jar was accepted");
            } catch (PackSource.Refused e) {
                yes(e.getMessage().contains("does not match the lock"), "drift refused: " + e.getMessage());
            }
            // through ModSync: a refused pack falls back to client-mods/, and says so
            Path server = Files.createDirectories(root.resolve("server/mods"));
            write(root.resolve("server/config/arbor-modsync.properties"), "pack-file=../pack/arbor-pack.json\n");
            ModSync sync = new ModSync(Side.SERVER, server);
            yes(sync.source().startsWith("pack refused: ") || sync.source().equals("client-mods/") || sync.source().contains("refused"),
                    "refused pack reported: " + sync.source());
            eq(0, sync.local().size(), "a refused pack serves the (empty) client-mods/ folder, not part of the pack");
            Files.delete(pack.resolve("mods/beta.jar"));
            jar(pack.resolve("mods"), "beta.jar", "id=beta\nversion=2.0\n", "b");
            ModSync good = new ModSync(Side.SERVER, server);
            eq(fp, good.fingerprint(), "ModSync serves the pack's set");
            yes(good.source().startsWith("pack smp 1.2.0 from arbor-pack.lock.json"), "source says where the set comes from: " + good.source());
            Entry served = good.local().get(0);
            eq(pack.resolve("mods/alpha.jar").toRealPath(), good.jarOf(served).toRealPath(), "the endpoint serves the pack's jar");
            ModSet.Message msg = ModSet.parse(good.serverMessage());
            eq("https://mirror.test/alpha.jar", msg.mods().get(0).url(), "the mirror is in the message");
            // a feed
            String base = "https://feed.test/site/latest.json";
            String feed = "{\"format\": \"arbor-feed/1\", \"pack\": \"smp\", \"version\": \"1.2.0\", \"fingerprint\": \"" + fp + "\", \"mods\": ["
                    + feedMod(ea) + "," + feedMod(eb) + "]}";
            PackSource.Loaded f = PackSource.fromFeed(base, (url, limit) -> feed.getBytes(StandardCharsets.UTF_8));
            eq("https://feed.test/site/mods/" + ea.sha256() + ".jar", f.entries().get(0).url(), "a relative feed url is resolved");
            eq(fp, ModSet.fingerprint(f.entries()), "feed set fingerprint");
            for (String bad : new String[] {feed.replace(fp, "111111111111"), feed.replace("arbor-feed/1", "arbor-feed/9"),
                    feed.replace("mods/" + ea.sha256() + ".jar", "ftp://x/a.jar"), feed.replace(ea.sha256(), "nothex")}) {
                try {
                    PackSource.fromFeed(base, (url, limit) -> bad.getBytes(StandardCharsets.UTF_8));
                    yes(false, "a bad feed was accepted");
                } catch (PackSource.Refused ok) {
                    checks++;
                }
            }
            // an id or version the clients' parser would refuse is refused when the set is loaded, not discovered by every client
            yes(ModSet.validIdAndVersion("alpha", "1.0.0"), "a plain id and version are valid");
            for (String[] bad : new String[][] {{"Alpha", "1"}, {"al pha", "1"}, {"alpha", "1 0"}, {"alpha", ""}, {"alpha\nmod", "1"}}) {
                yes(!ModSet.validIdAndVersion(bad[0], bad[1]), "invalid id/version refused: " + bad[0] + " " + bad[1]);
            }
            String badId = feed.replace("\"id\": \"alpha\"", "\"id\": \"Al pha\"");
            if (!badId.equals(feed)) {
                try {
                    PackSource.fromFeed(base, (url, limit) -> badId.getBytes(StandardCharsets.UTF_8));
                    yes(false, "a feed with an invalid id was accepted");
                } catch (PackSource.Refused ok) {
                    yes(ok.getMessage().contains("characters the mod set message does not allow"), "refused for the id, not the fingerprint: " + ok.getMessage());
                }
            }
            try {
                PackSource.fromFeed(base, (url, limit) -> { throw new IOException("HTTP 503"); });
                yes(false, "an unreachable feed was accepted");
            } catch (PackSource.Refused ok) {
                checks++;
            }
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static String feedMod(Entry e) {
        return "{\"id\": \"" + e.id() + "\", \"version\": \"" + e.version() + "\", \"sha256\": \"" + e.sha256() + "\", \"size\": " + e.size()
                + ", \"url\": \"mods/" + e.sha256() + ".jar\"}";
    }

    private static String lock(String pack, String version, Entry a, String fileA, Entry b, String fileB, String fp) {
        return "{\"format\": \"arbor-pack-lock/1\", \"pack\": \"" + pack + "\", \"version\": \"" + version + "\", \"client\": ["
                + "{\"id\": \"" + a.id() + "\", \"version\": \"" + a.version() + "\", \"sha256\": \"" + a.sha256() + "\", \"size\": " + a.size()
                + ", \"file\": \"" + fileA + "\"},"
                + "{\"id\": \"" + b.id() + "\", \"version\": \"" + b.version() + "\", \"sha256\": \"" + b.sha256() + "\", \"size\": " + b.size()
                + ", \"file\": \"" + fileB + "\"}], \"client_fingerprint\": \"" + fp + "\", \"server\": [], \"server_fingerprint\": \"90a65eb4909e\"}";
    }

    private static void refused(Path pack, String packJson, String lockJson, String expect, String what) throws Exception {
        write(pack.resolve("arbor-pack.json"), packJson);
        write(pack.resolve("arbor-pack.lock.json"), lockJson);
        try {
            PackSource.fromLock(pack.resolve("arbor-pack.json"), pack.resolve("arbor-pack.lock.json"), null);
            yes(false, what + " was accepted");
        } catch (PackSource.Refused e) {
            yes(e.getMessage().contains(expect), what + " refused with the right reason: " + e.getMessage());
        }
    }
}
