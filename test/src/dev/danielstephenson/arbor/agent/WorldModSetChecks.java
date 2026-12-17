package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Offline checks for the per-world mod-set record ("this world last ran with a different mod set"). */
final class WorldModSetChecks {
    private WorldModSetChecks() {}

    static void run() throws IOException {
        Path root = Files.createTempDirectory("arbor-worldmodsets");
        Path mods = Files.createDirectories(root.resolve("mods"));
        Path data = root.resolve("arbor-data");
        Path world = Files.createDirectories(root.resolve("world"));
        Files.writeString(world.resolve("level.dat"), "vanilla");
        Files.writeString(mods.resolve("alpha.jar"), "alpha 1");
        Files.writeString(mods.resolve("beta.jar"), "beta 1");
        Files.writeString(mods.resolve("notes.txt"), "not a jar");

        Map<String, String> set = WorldModSets.scan(mods);
        check(set.keySet().equals(java.util.Set.of("alpha", "beta")), "only jars count: " + set.keySet());
        check(set.get("alpha").length() == 64, "sha256 hex: " + set.get("alpha"));

        Instant t1 = Instant.parse("2026-12-13T10:00:00Z");
        WorldModSets.Outcome first = WorldModSets.check(data, "My World", set, t1);
        check(first.result() == WorldModSets.Result.FIRST_RUN && WorldModSets.warning("My World", first) == null,
                "the first run only records");
        check(Files.isRegularFile(data.resolve("world-mod-sets").resolve(WorldModSets.safeKey("My World") + ".json")),
                "record written under arbor-data");
        WorldModSets.Outcome same = WorldModSets.check(data, "My World", WorldModSets.scan(mods), t1.plusSeconds(60));
        check(same.result() == WorldModSets.Result.SAME && WorldModSets.warning("My World", same) == null,
                "the same set is silent");

        Files.writeString(mods.resolve("beta.jar"), "beta 2");       // changed
        Files.writeString(mods.resolve("gamma.jar"), "gamma");       // added
        Files.delete(mods.resolve("alpha.jar"));                      // removed
        // a damaged record is set aside and the world recorded again, instead of failing on every join
        Path damaged = data.resolve("world-mod-sets").resolve(WorldModSets.safeKey("Broken") + ".json");
        Files.createDirectories(damaged.getParent());
        Files.writeString(damaged, "{ not json");
        WorldModSets.Outcome repaired = WorldModSets.check(data, "Broken", WorldModSets.scan(mods), t1.plusSeconds(90));
        check(repaired.result() == WorldModSets.Result.FIRST_RUN, "a damaged record counts as a first run");
        check(Files.isRegularFile(damaged.resolveSibling(WorldModSets.safeKey("Broken") + ".unreadable.json")), "the damaged record is kept aside");
        check(WorldModSets.check(data, "Broken", WorldModSets.scan(mods), t1.plusSeconds(95)).result() == WorldModSets.Result.SAME,
                "after the repair the world compares normally");
        WorldModSets.Outcome changed = WorldModSets.check(data, "My World", WorldModSets.scan(mods), t1.plusSeconds(120));
        check(changed.result() == WorldModSets.Result.CHANGED, "a different set is reported");
        check(changed.diff().added().equals(List.of("gamma")) && changed.diff().removed().equals(List.of("alpha"))
                && changed.diff().changed().equals(List.of("beta")), "diff lists: " + changed.diff());
        String warning = WorldModSets.warning("My World", changed);
        check(warning != null && warning.contains("last ran with a different mod set")
                && warning.contains("1 added (gamma), 1 removed (alpha), 1 changed (beta)")
                && warning.contains("2026-12-13T10:00:00Z"), "warning text: " + warning);
        check(Files.isRegularFile(data.resolve("world-mod-sets").resolve(WorldModSets.safeKey("My World") + ".previous.json")),
                "the older record is kept");
        check(WorldModSets.check(data, "My World", WorldModSets.scan(mods), t1.plusSeconds(180)).result() == WorldModSets.Result.SAME,
                "after the warning the new set is the record (no nagging)");

        // another world has its own record; odd names stay inside the folder
        check(WorldModSets.check(data, "Other", WorldModSets.scan(mods), t1).result() == WorldModSets.Result.FIRST_RUN, "worlds are separate");
        String key = WorldModSets.safeKey("../../evil/name:*");
        check(!key.contains("/") && !key.contains("..") && !key.startsWith("."), "safe key: " + key);
        check(WorldModSets.safeKey("plain-1.world_x").equals("plain-1.world_x"), "plain names are kept");

        // the world folder is never touched
        try (var files = Files.list(world)) {
            check(files.map(p -> p.getFileName().toString()).sorted().toList().equals(List.of("level.dat")), "nothing written into the world");
        }
        check(Files.readString(world.resolve("level.dat")).equals("vanilla"), "world data unchanged");
        System.out.println("WorldModSetChecks: PASS");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
