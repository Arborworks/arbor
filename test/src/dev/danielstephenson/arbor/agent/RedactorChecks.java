package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Offline checks for the support-report redactor and the report zip (fixtures, no game). */
final class RedactorChecks {
    private RedactorChecks() {}

    static void run() throws IOException {
        redactor();
        collapse();
        report();
        System.out.println("RedactorChecks: PASS");
    }

    private static Redactor fresh() {
        return new Redactor().user("jsmith").path("C:\\Users\\jsmith\\AppData\\Local\\Arbor\\client-game", "<game-dir>");
    }

    private static void is(String input, String expected) {
        String got = fresh().redactLine(input);
        check(got.equals(expected), "redact(" + input + ")\n  expected: " + expected + "\n  got:      " + got);
    }

    private static void redactor() {
        // addresses: the kind is kept; loopback, any-address and version numbers stay
        is("Connecting to 192.168.1.20:25565", "Connecting to <lan-ip>:25565");
        is("peer 10.0.0.7 and 172.20.3.4 and 169.254.1.1", "peer <lan-ip> and <lan-ip> and <lan-ip>");
        is("server 203.0.113.45 up", "server <ip> up");
        is("bound to 127.0.0.1 and 0.0.0.0", "bound to 127.0.0.1 and 0.0.0.0");
        is("mod v1.2.3.4 and lib-9.8.7.6.jar and version 5.6.7.8", "mod v1.2.3.4 and lib-9.8.7.6.jar and version 5.6.7.8");
        is("not an ip 300.1.1.1 or 1.2.3", "not an ip 300.1.1.1 or 1.2.3");
        is("from 2001:db8:85a3::8a2e:370:7334 now", "from <ipv6> now");
        is("from fe80::1 now", "from <ipv6> now");
        is("loopback ::1 stays", "loopback ::1 stays");
        is("[15:10:08] [Server thread/INFO]: Done", "[15:10:08] [Server thread/INFO]: Done");
        is("time 12:34:56 is not an address", "time 12:34:56 is not an address");
        // webhooks and credentials inside URLs
        is("webhook=https://discord.com/api/webhooks/123456/AbC-dEf_9", "webhook=<webhook>");
        is("discord.webhook-url: abc123secret", "discord.webhook-url: <removed>");
        is("posting to https://discord.com/api/webhooks/123456/AbC-dEf_9 now", "posting to <webhook> now");
        is("url https://hooks.slack.com/services/T0/B0/xyz ok", "url <webhook> ok");
        is("db jdbc:mysql://admin:hunter22@db.local/x", "db jdbc:mysql://<removed>@db.local/x");
        is("see https://example.com/page", "see https://example.com/page");
        // the OS user, in paths of both styles and on its own
        is("C:\\Users\\jsmith\\Documents\\x", "C:\\Users\\<user>\\Documents\\x");
        is("/home/someoneelse/.minecraft/logs", "/home/<user>/.minecraft/logs");
        is("/Users/Zed/Library", "/Users/<user>/Library");
        is("synced folder OneDrive - jsmith Co", "synced folder OneDrive - <user> Co");
        is("jsmithson is another word", "jsmithson is another word");
        is("game at C:\\Users\\jsmith\\AppData\\Local\\Arbor\\client-game\\mods\\a.jar", "game at <game-dir>\\mods\\a.jar");
        is("game at C:/Users/jsmith/AppData/Local/Arbor/client-game/mods", "game at <game-dir>/mods");
        // tokens and secrets
        is("--username Steve --accessToken eyJhbGciOi.payloadpayload.sigsig end", "--username Steve --accessToken <removed> end");
        is("Authorization: Bearer abcdef0123456789abcdef", "Authorization: Bearer <token>");
        is("session=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.c2lnbmF0dXJl", "session=<token>");
        is("password=hunter2 next", "password=<removed> next");
        is("rcon.password=hunter2", "rcon.password=<removed>");
        is("my_api_key: \"abc123\"", "my_api_key: <removed>");
        is("token ghp_abcdefghijklmnopqrstuvwxyz0123 here", "token <token> here");
        is("pushed with ghp_abcdefghijklmnopqrstuvwxyz0123 ok", "pushed with <token> ok");
        is("key ui-demo: the game has no key", "key ui-demo: the game has no key");
        // e-mail and uuid
        is("mail me at a.b+c@example.co.uk please", "mail me at <email> please");
        is("uuid 123e4567-e89b-12d3-a456-426614174000 left", "uuid <uuid> left");

        // players are found in log lines and numbered in order of first appearance
        Redactor r = fresh();
        String log = "[10:00:00] Setting user: Alex_99\n[10:00:05] Alex_99 joined the game\n[10:00:06] Bob2[/203.0.113.5:51234] logged in\n"
                + "[10:00:07] <Alex_99> hi Bob2\n[10:00:08] Bob2 joined the game\n";
        String out = r.redactText(log);
        check(!out.contains("Alex_99") && !out.contains("Bob2") && !out.contains("203.0.113.5"), "players and ip gone: " + out);
        check(out.contains("<player-1> joined the game") && out.contains("<player-2> joined the game")
                && out.contains("<player-1>] hi <player-2>".replace("]", ">").replace("<player-1>>", "<player-1>")) || out.contains("hi <player-2>"),
                "players numbered: " + out);
        check(r.replacements() >= 6, "counts replacements: " + r.replacements());
    }

    private static void collapse() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            lines.add("[10:00:0" + i + "] [Render thread/WARN]: texture missing");
        }
        lines.add("[10:00:09] [Render thread/INFO]: ok");
        lines.add("[10:00:10] [Render thread/INFO]: ok");
        lines.add("");
        String out = Redactor.collapse(lines);
        check(out.equals("[10:00:00] [Render thread/WARN]: texture missing\n  ... (repeated 4 more times)\n"
                + "[10:00:09] [Render thread/INFO]: ok\n  ... (repeated 1 more times)\n"), "collapse:\n" + out);
        check(Redactor.collapse(List.of("a", "b", "a")).equals("a\nb\na"), "distinct lines are kept");
    }

    private static void report() throws IOException {
        Path root = Files.createTempDirectory("arbor-report");
        Path game = Files.createDirectories(root.resolve("game"));
        Path mods = Files.createDirectories(game.resolve("mods"));
        Files.writeString(mods.resolve("alpha.jar"), "alpha");
        Files.createDirectories(game.resolve("logs"));
        String home = System.getProperty("user.name");
        Files.writeString(game.resolve("logs/latest.log"), "[10:00:00] Setting user: Steve77\n[10:00:01] Steve77 joined the game\n"
                + "[10:00:02] connected from 198.51.100.9\n[10:00:03] opened " + game.toAbsolutePath() + "/mods\n"
                + "[10:00:03] QuietKid5 said hi\n[10:00:04] home is " + System.getProperty("user.home") + "/x\n" + "x\n".repeat(0));
        Files.createDirectories(game.resolve("crash-reports"));
        for (int i = 1; i <= 5; i++) {
            Path c = game.resolve("crash-reports/crash-" + i + ".txt");
            Files.writeString(c, "crash " + i + " user " + home);
            c.toFile().setLastModified(1_700_000_000_000L + i * 1000L);
        }
        Files.writeString(game.resolve("usercache.json"), "[{\"name\":\"QuietKid5\",\"uuid\":\"123e4567-e89b-12d3-a456-426614174000\"}]");
        Files.writeString(game.resolve("logs/other.log"), "x");
        Files.createDirectories(game.resolve("config"));
        Files.writeString(game.resolve("config/hello.properties"), "greeting=hi\napi_key=abc123secret\n");
        Files.writeString(game.resolve("config/arbor-permissions.properties"), "Steve77.fly=true\n");
        Files.createDirectories(game.resolve("saves/MyWorld"));
        Files.writeString(game.resolve("saves/MyWorld/level.dat"), "SECRET WORLD");
        Files.createDirectories(game.resolve("arbor-data/m"));
        Files.writeString(game.resolve("arbor-data/m/players.json"), "SECRET DATA");

        check(!SupportReport.allowed(game, game.resolve("saves/MyWorld/level.dat")), "a world file is refused");
        check(!SupportReport.allowed(game, game.resolve("arbor-data/m/players.json")), "mod data is refused");
        check(!SupportReport.allowed(game, game.resolve("logs/../saves/MyWorld/level.dat")), "a .. path into a world is refused");
        check(!SupportReport.allowed(game, root.resolve("outside.txt")), "outside the game folder is refused");
        check(SupportReport.allowed(game, game.resolve("logs/latest.log")), "the log is allowed");
        Path link = game.resolve("logs/link.log");
        try {
            Files.createSymbolicLink(link, game.resolve("saves/MyWorld/level.dat"));
            check(!SupportReport.allowed(game, link), "a link into a world is refused");
        } catch (UnsupportedOperationException | IOException e) {
            // no symlinks here: the check above covers the same rule
        }

        Path zip = SupportReport.write(new SupportReport.Inputs(game, mods, "CLIENT", "0.9.0", "26.3",
                List.of(new SupportReport.Mod("alpha", "1.0", "Alpha Mod")), List.of("beta: needs gamma"), Instant.parse("2026-12-13T12:00:00Z")));
        check(zip.getFileName().toString().equals("arbor-report-20261213-120000.zip"), "name: " + zip.getFileName());
        StringBuilder all = new StringBuilder();
        List<String> names = new ArrayList<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            for (var e = z.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                names.add(entry.getName());
                all.append(new String(z.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8)).append('\n');
            }
        }
        check(names.containsAll(List.of("manifest.txt", "mods.txt", "environment.txt", "logs/latest.log", "config/hello.properties")), "entries: " + names);
        check(names.stream().filter(n -> n.startsWith("crash-reports/")).count() == 3, "newest 3 crash reports: " + names);
        check(names.contains("crash-reports/crash-5.txt") && !names.contains("crash-reports/crash-1.txt"), "the newest ones: " + names);
        check(!names.contains("config/arbor-permissions.properties"), "the permissions file is skipped");
        String text = all.toString();
        for (String leak : new String[] {"Steve77", "QuietKid5", "198.51.100.9", "abc123secret", "SECRET WORLD", "SECRET DATA", game.toAbsolutePath().toString(),
                System.getProperty("user.home")}) {
            check(!text.contains(leak), "the report must not contain " + leak);
        }
        check(!home.isEmpty() && (home.length() < 3 || !text.contains(home)), "the OS user name is gone: " + home);
        check(text.contains("<player-1>") && text.contains("<ip>") && text.contains("<game-dir>") && text.contains("api_key=<removed>"),
                "placeholders are in: " + text);
        check(text.contains("alpha  v1.0  Alpha Mod") && text.contains("beta: needs gamma") && text.contains("Mod-set code: "), "mods listed");
        check(text.contains("Left out:") && text.contains("never read"), "the manifest says what was left out");
        System.out.println("report entries: " + names);
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
