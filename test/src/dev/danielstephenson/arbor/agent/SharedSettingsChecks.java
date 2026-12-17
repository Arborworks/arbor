package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ConfigScope;
import dev.danielstephenson.arbor.api.ModLogger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Shared config values: the wire form, in-memory application, revert, and that the player's file is never touched. */
final class SharedSettingsChecks {
    private SharedSettingsChecks() {}

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("SharedSettingsChecks: " + what);
        }
    }

    static void run() throws Exception {
        // wire
        List<SharedSettings.Entry> in = List.of(new SharedSettings.Entry("m", "a key", "x y=1\nz%", false),
                new SharedSettings.Entry("m", "n", "7", true));
        String wire = SharedSettings.encode(in);
        check(wire.startsWith("arbor-settings 1\n"), "header");
        check(SharedSettings.decode(wire).equals(in), "round trip");
        check(SharedSettings.decode("garbage").isEmpty(), "no header");
        // a hostile server cannot restyle or forge lines on the Mods screens with colour codes or control characters
        String hostile = "arbor-settings 1\nset m k S ok\nset m k2 S %C2%A7cRED\nset m k3 S a%07b\nset m%C2%A7 k4 S v\n";
        check(SharedSettings.decode(hostile).size() == 1 && SharedSettings.decode(hostile).get(0).key().equals("k"),
                "values with a section sign or control character are dropped: " + SharedSettings.decode(hostile));
        check(SharedSettings.decode("arbor-settings 1\nset m k S %zz\nfuture x y\nset m k S ok\n").size() == 1, "bad lines skipped");

        // config: client declares volume shared, name personal, port shared+restart
        Path dir = Files.createTempDirectory("arbor-shared");
        Path file = dir.resolve("m.properties");
        Files.writeString(file, "volume=3\nname=mine\nport=1\n");
        PropertiesConfig c = new PropertiesConfig(file, new ModLogger() {
            public void info(String m) {}
            public void warn(String m) {}
        });
        c.declare("volume", ConfigScope.SHARED);
        c.declare("port", ConfigScope.SHARED, true);
        check(c.getInt("volume", 5) == 3 && c.getInt("port", 0) == 1, "own values");
        check(c.sharedEntries("m").size() == 2, "server sends the shared keys only");
        boolean changed = c.applyServer(List.of(new SharedSettings.Entry("m", "volume", "11", false),
                new SharedSettings.Entry("m", "name", "evil", false), new SharedSettings.Entry("m", "port", "9", true)));
        check(changed, "applied");
        check(c.getInt("volume", 5) == 11, "server value read");
        check("mine".equals(c.get("name", "x")), "a personal key is not reachable by the server");
        check(c.getInt("port", 0) == 1 && "9".equals(c.restartServerValue("port")), "needs-restart listed, not applied");
        c.save("m", java.util.Map.of("name", "renamed"));
        String saved = Files.readString(file);
        check(saved.contains("volume=3") && !saved.contains("volume=11"), "the file never gets the server's value");
        check(c.revertServer() && c.getInt("volume", 5) == 3 && c.restartServerValue("port") == null, "revert");
        check(!c.revertServer(), "second revert changes nothing");
        System.out.println("SharedSettingsChecks: PASS");
    }
}
