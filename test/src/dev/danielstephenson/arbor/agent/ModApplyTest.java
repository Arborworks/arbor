package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.agent.ModApply.Outcome;
import dev.danielstephenson.arbor.agent.ModSet.Entry;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

/** Staging, apply, rollback and backup rules on real files in temp folders (docs/mod-set-sync.md, section 4; no game). */
public final class ModApplyTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        plan();
        staging();
        applying();
        rollback();
        failures();
        System.out.println("ModApplyTest: PASS (" + checks + " checks)");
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

    private static byte[] jarBytes(String id, String version, String payload) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (JarOutputStream j = new JarOutputStream(bytes)) {
            JarEntry d = new JarEntry("arbor-mod.properties");
            d.setTime(1_700_000_000_000L);
            j.putNextEntry(d);
            j.write(("id=" + id + "\nversion=" + version + "\n").getBytes(StandardCharsets.UTF_8));
            j.closeEntry();
            JarEntry p = new JarEntry("payload.txt");
            p.setTime(1_700_000_000_000L);
            j.putNextEntry(p);
            j.write(payload.getBytes(StandardCharsets.UTF_8));
            j.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static Path jar(Path dir, String file, String id, String version, String payload) throws IOException {
        Files.createDirectories(dir);
        Path p = dir.resolve(file);
        Files.write(p, jarBytes(id, version, payload));
        return p;
    }

    private static List<String> names(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    private static void plan() {
        ModStage.Plan p = new ModStage.Plan("smp", "1.2", "0c79a628acde", true,
                List.of(new ModStage.Add("alpha", "1.0.0", "ab".repeat(32), "alpha-1.0.0.jar")), List.of("alpha-0.9.jar", "we\"ird.jar"));
        eq(p, ModStage.Plan.parse(p.toJson()), "plan round trip (quotes escaped)");
        for (String bad : new String[] {"../x.jar", "a/b.jar", ".hidden.jar", "a\\b.jar", ""}) {
            try {
                ModStage.safeName(bad);
                yes(false, "accepted " + bad);
            } catch (IllegalArgumentException ok) {
                checks++;
            }
        }
        try {
            ModStage.Plan.parse(p.toJson().replace("arbor-plan/1", "arbor-plan/2"));
            yes(false, "accepted another plan format");
        } catch (IllegalArgumentException ok) {
            checks++;
        }
        try {
            ModStage.Plan.parse(p.toJson().replace("alpha-0.9.jar", "../alpha-0.9.jar"));
            yes(false, "a plan reached outside mods/");
        } catch (IllegalArgumentException ok) {
            checks++;
        }
        Entry e = new Entry("~loose jar", "1.0", "ab".repeat(32), 5, "https://m.test/a.jar");
        eq(List.of("https://m.test/a.jar", "http://play.example.test:25834/mods/" + e.sha256() + ".jar"),
                ModStage.urls(e, ":25834", "play.example.test"), "mirror first, then the server's endpoint");
        eq("http://[::1]:7/mods/" + e.sha256() + ".jar", ModStage.urls(new Entry("a", "1", e.sha256()), ":7", "::1").get(0), "ipv6 host");
        eq(List.of(), ModStage.urls(new Entry("a", "1", e.sha256()), "", "h"), "no endpoint, no mirror");
        eq("loose_jar-1.0.jar", e.installName(), "install name is file-system safe");
    }

    /** A fake server: url -> bytes, counting requests. */
    private static ModStage.Fetcher server(java.util.Map<String, byte[]> files, List<String> asked) {
        return (url, limit) -> {
            asked.add(url);
            byte[] b = files.get(url);
            if (b == null) {
                throw new IOException("HTTP 404");
            }
            return java.util.Arrays.copyOf(b, (int) Math.min(b.length, limit));
        };
    }

    private record World(Path game, Path mods, ModSet.Message server, ModSet.Diff diff, java.util.Map<String, byte[]> files) {}

    /** Server set: alpha 2.0, beta 1.0, gamma 1.0. Client has alpha 1.0 (old), beta 1.0 (same), delta (extra). */
    private static World world(Path root) throws IOException {
        Path game = root.resolve("game");
        Path mods = game.resolve("mods");
        jar(mods, "alpha-old.jar", "alpha", "1.0", "old alpha");
        jar(mods, "beta.jar", "beta", "1.0", "beta");
        jar(mods, "delta.jar", "delta", "1", "delta");
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        List<Entry> server = new ArrayList<>();
        for (String[] m : new String[][] {{"alpha", "2.0", "new alpha"}, {"beta", "1.0", "beta"}, {"gamma", "1.0", "gamma"}}) {
            byte[] b = jarBytes(m[0], m[1], m[2]);
            Entry e = new Entry(m[0], m[1], ModSet.sha256(b), b.length, "");
            server.add(e);
            files.put("http://play.test:9/mods/" + e.sha256() + ".jar", b);
        }
        ModSet.Message msg = ModSet.parse(ModSet.encodeServer(server, "warn", ":9"));
        ModSet.Diff diff = ModSet.diff(msg.mods(), ModSet.scan(mods, s -> { }));
        return new World(game, mods, msg, diff, files);
    }

    private static Path temp() throws IOException {
        return Files.createTempDirectory("modapply-test");
    }

    private static void rm(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static void staging() throws Exception {
        Path root = temp();
        try {
            World w = world(root);
            eq("missing gamma; different alpha; extra delta", w.diff().summary(), "the diff to fix");
            List<String> asked = new ArrayList<>();
            List<String> said = new ArrayList<>();
            ModStage.Plan plan = ModStage.stage(w.game(), w.server(), w.diff(), false, "play.test", server(w.files(), asked), said::add);
            eq(List.of("alpha-2.0.jar", "gamma-1.0.jar"), plan.add().stream().map(ModStage.Add::file).toList(), "staged files");
            eq(List.of("alpha-old.jar"), plan.moveAside(), "only the replaced jar moves aside without match-exactly");
            Path folder = w.game().resolve("mods-staged").resolve(w.server().fingerprint());
            eq(List.of("alpha-2.0.jar", "gamma-1.0.jar", "plan.json"), names(folder), "stage folder (no temp files left)");
            yes(Files.isRegularFile(w.game().resolve("mods-staged/pending.json")), "pending slot written");
            eq(w.server().fingerprint(), ModStage.Plan.parse(Files.readString(folder.resolve("plan.json"))).fingerprint(), "plan.json on disk");
            eq(List.of("alpha-old.jar", "beta.jar", "delta.jar"), names(w.mods()), "mods/ untouched by staging");
            eq(2, asked.size(), "two downloads");
            // resumable: a second stage downloads nothing
            asked.clear();
            ModStage.stage(w.game(), w.server(), w.diff(), true, "play.test", server(w.files(), asked), said::add);
            eq(0, asked.size(), "already staged files are skipped");
            yes(Files.readString(folder.resolve("plan.json")).contains("\"delta.jar\""), "match exactly moves the extra jar aside");
            // a download whose bytes do not match is thrown away and nothing is planned
            Path root2 = temp();
            try {
                World v = world(root2);
                String url = v.files().keySet().iterator().next();
                byte[] flipped = v.files().get(url).clone();
                flipped[flipped.length - 1] ^= 1; // same length, other bytes
                v.files().put(url, flipped);
                try {
                    ModStage.stage(v.game(), v.server(), v.diff(), false, "play.test", server(v.files(), new ArrayList<>()), s -> { });
                    yes(false, "a tampered download was accepted");
                } catch (ModStage.StageException e) {
                    yes(e.getMessage().contains("hash") || e.getMessage().contains("alpha"), "tampered download refused: " + e.getMessage());
                }
                Path f = v.game().resolve("mods-staged").resolve(v.server().fingerprint());
                yes(!Files.exists(f.resolve("plan.json")) && !Files.exists(v.game().resolve("mods-staged/pending.json")), "no plan, no pending slot");
                yes(names(f).stream().noneMatch(n -> n.startsWith(".") || n.equals("alpha-2.0.jar")), "no partial file kept: " + names(f));
            } finally {
                rm(root2);
            }
            // a mirror that fails falls back to the server's endpoint; a mirror with the wrong bytes does too
            Path root3 = temp();
            try {
                World v = world(root3);
                List<Entry> withMirror = v.server().mods().stream()
                        .map(e -> new Entry(e.id(), e.version(), e.sha256(), e.size(), "https://mirror.test/" + e.id() + ".jar")).toList();
                v.files().put("https://mirror.test/alpha.jar", "wrong".getBytes(StandardCharsets.UTF_8));
                ModSet.Message msg = ModSet.parse(ModSet.encodeServer(withMirror, "warn", ":9"));
                List<String> asked2 = new ArrayList<>();
                ModStage.stage(v.game(), msg, ModSet.diff(msg.mods(), ModSet.scan(v.mods(), s -> { })), false, "play.test",
                        server(v.files(), asked2), s -> { });
                eq("https://mirror.test/alpha.jar", asked2.get(0), "mirror tried first");
                yes(asked2.get(1).startsWith("http://play.test:9/mods/"), "then the server's endpoint: " + asked2);
            } finally {
                rm(root3);
            }
        } finally {
            rm(root);
        }
    }

    private static final LocalDateTime T1 = LocalDateTime.of(2026, 12, 13, 15, 0, 0);

    private static void applying() throws Exception {
        Path root = temp();
        try {
            World w = world(root);
            eq(Outcome.NOTHING_PENDING, ModApply.atLaunch(w.mods(), s -> { }, () -> T1).outcome(), "nothing pending");
            ModStage.stage(w.game(), w.server(), w.diff(), true, "play.test", server(w.files(), new ArrayList<>()), s -> { });
            byte[] keep = Files.readAllBytes(w.mods().resolve("beta.jar"));
            List<String> log = new ArrayList<>();
            ModApply.Result r = ModApply.atLaunch(w.mods(), log::add, () -> T1);
            eq(Outcome.APPLIED, r.outcome(), "applied: " + r.message());
            eq(List.of("alpha-2.0.jar", "beta.jar", "gamma-1.0.jar"), names(w.mods()), "mods/ is now the server's set");
            eq(w.server().fingerprint(), ModSet.fingerprint(ModSet.scan(w.mods(), s -> { })), "same fingerprint as the server");
            yes(java.util.Arrays.equals(keep, Files.readAllBytes(w.mods().resolve("beta.jar"))), "an unchanged jar is untouched");
            eq(List.of("alpha-old.jar", "beta.jar", "delta.jar"), names(w.game().resolve("mods-backup/20261213-150000")), "full backup of the old set");
            eq(List.of("alpha-old.jar", "delta.jar"), names(w.game().resolve("mods-disabled/20261213-150000")), "replaced and extra jars moved, not deleted");
            yes(!Files.exists(w.game().resolve("mods-staged/pending.json")), "pending slot cleared");
            eq("probation", ModApply.lastStatus(w.mods()), "on probation until the title screen");
            // second launch before confirming: rolled back
            ModApply.Result back = ModApply.atLaunch(w.mods(), log::add, () -> T1.plusMinutes(5));
            eq(Outcome.ROLLED_BACK, back.outcome(), "rolled back: " + back.message());
            eq(List.of("alpha-old.jar", "beta.jar", "delta.jar"), names(w.mods()), "previous set restored");
            eq(List.of("alpha-2.0.jar", "gamma-1.0.jar"), names(w.game().resolve("mods-disabled/20261213-150000-failed")), "the new jars are kept, not deleted");
            eq("rolled-back", ModApply.lastStatus(w.mods()), "status rolled-back");
            eq(Outcome.NOTHING_PENDING, ModApply.atLaunch(w.mods(), log::add, () -> T1.plusMinutes(6)).outcome(), "and then it stays quiet");
        } finally {
            rm(root);
        }
    }

    private static void rollback() throws Exception {
        Path root = temp();
        try {
            World w = world(root);
            ModStage.stage(w.game(), w.server(), w.diff(), false, "play.test", server(w.files(), new ArrayList<>()), s -> { });
            eq(Outcome.APPLIED, ModApply.atLaunch(w.mods(), s -> { }, () -> T1).outcome(), "applied");
            yes(ModApply.confirm(w.mods()), "confirm at the title screen");
            eq("confirmed", ModApply.lastStatus(w.mods()), "confirmed");
            eq(Outcome.NOTHING_PENDING, ModApply.atLaunch(w.mods(), s -> { }, () -> T1.plusMinutes(1)).outcome(), "a confirmed set is not rolled back");
            eq(List.of("alpha-2.0.jar", "beta.jar", "delta.jar", "gamma-1.0.jar"), names(w.mods()), "confirmed set stays (extra kept: no match-exactly)");
            // backups: only the newest five are kept
            for (int n = 1; n <= 7; n++) {
                int i = n;
                Path stage = w.game().resolve("mods-staged").resolve("0123456789ab");
                Files.createDirectories(stage);
                byte[] b = jarBytes("n" + i, "1", "n" + i);
                String file = "n" + i + "-1.jar";
                Files.write(stage.resolve(file), b);
                Files.writeString(stage.resolve("plan.json"), new ModStage.Plan("", "", "0123456789ab", false,
                        List.of(new ModStage.Add("n" + i, "1", ModSet.sha256(b), file)), List.of()).toJson());
                Files.writeString(w.game().resolve("mods-staged/pending.json"), "{\"format\": \"arbor-pending/1\", \"fingerprint\": \"0123456789ab\"}");
                eq(Outcome.APPLIED, ModApply.atLaunch(w.mods(), s -> { }, () -> T1.plusHours(i)).outcome(), "apply " + i);
                ModApply.confirm(w.mods());
            }
            eq(ModApply.KEEP_BACKUPS, names(w.game().resolve("mods-backup")).size(), "only the newest backups are kept");
        } finally {
            rm(root);
        }
    }

    private static void failures() throws Exception {
        // a staged file changed after staging: nothing is touched
        Path root = temp();
        try {
            World w = world(root);
            ModStage.stage(w.game(), w.server(), w.diff(), true, "play.test", server(w.files(), new ArrayList<>()), s -> { });
            Files.writeString(w.game().resolve("mods-staged").resolve(w.server().fingerprint()).resolve("gamma-1.0.jar"), "corrupt");
            ModApply.Result r = ModApply.atLaunch(w.mods(), s -> { }, () -> T1);
            eq(Outcome.FAILED, r.outcome(), "corrupt stage refused");
            eq(List.of("alpha-old.jar", "beta.jar", "delta.jar"), names(w.mods()), "mods/ untouched");
            yes(!Files.exists(w.game().resolve("mods-backup")), "no backup needed when nothing was going to change");
            yes(Files.exists(w.game().resolve("mods-staged/pending.json.failed")), "the broken pending slot is set aside, not retried every launch");
            eq(Outcome.NOTHING_PENDING, ModApply.atLaunch(w.mods(), s -> { }, () -> T1).outcome(), "next launch is quiet");
        } finally {
            rm(root);
        }
        // a failure half way (the mods folder cannot take a file): everything is put back
        root = temp();
        try {
            World w = world(root);
            ModStage.stage(w.game(), w.server(), w.diff(), true, "play.test", server(w.files(), new ArrayList<>()), s -> { });
            Files.createDirectory(w.mods().resolve("gamma-1.0.jar")); // a directory where the jar must go
            Files.writeString(w.mods().resolve("gamma-1.0.jar/keep.txt"), "not empty, so it cannot be replaced");
            ModApply.Result r = ModApply.atLaunch(w.mods(), s -> { }, () -> T1);
            eq(Outcome.FAILED, r.outcome(), "half-way failure: " + r.message());
            yes(r.message().contains("restored"), "says it restored");
            eq(List.of("alpha-old.jar", "beta.jar", "delta.jar"), names(w.mods()).stream().filter(n -> n.endsWith(".jar") && !n.startsWith("gamma")).toList(),
                    "the old jars are back");
            yes(!Files.isRegularFile(w.mods().resolve("alpha-2.0.jar")), "the half-installed jar is gone from mods/ (moved, not deleted)");
            yes(Files.isRegularFile(w.game().resolve("mods-disabled/20261213-150000-failed/alpha-2.0.jar")), "and kept in mods-disabled");
        } finally {
            rm(root);
        }
        // an unreadable pending slot
        root = temp();
        try {
            Path game = root.resolve("game");
            Files.createDirectories(game.resolve("mods-staged"));
            Files.createDirectories(game.resolve("mods"));
            Files.writeString(game.resolve("mods-staged/pending.json"), "not json");
            eq(Outcome.FAILED, ModApply.atLaunch(game.resolve("mods"), s -> { }, () -> T1).outcome(), "unreadable slot reported, not thrown");
            Files.writeString(game.resolve("mods-staged/pending.json"), "{\"format\": \"arbor-pending/1\", \"fingerprint\": \"../../etc/x\"}");
            eq(Outcome.FAILED, ModApply.atLaunch(game.resolve("mods"), s -> { }, () -> T1).outcome(), "a fingerprint that is not 12 hex digits is refused");
        } finally {
            rm(root);
        }
    }
}
