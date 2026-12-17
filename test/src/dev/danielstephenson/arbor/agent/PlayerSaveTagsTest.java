package dev.danielstephenson.arbor.agent;

import java.util.LinkedHashSet;
import java.util.Set;

/** PlayerSave over scoreboard tags: round trip, replace, namespacing between mods, limits, refusal (no game). */
public final class PlayerSaveTagsTest {
    static int failures;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) {
            failures++;
        }
    }

    /** A player's tag set as the game keeps it (cap 1024 like Entity.addTag). */
    static final class FakeTags implements PlayerSaveTags.Tags {
        final Set<String> set = new LinkedHashSet<>();
        int cap = 1024;
        @Override public Set<String> all() { return Set.copyOf(set); }
        @Override public boolean add(String t) { return set.size() < cap && set.add(t); }
        @Override public boolean remove(String t) { return set.remove(t); }
    }

    static boolean throwsIae(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    public static void main(String[] args) {
        FakeTags tags = new FakeTags();
        tags.set.add("hero");
        PlayerSaveTags econ = new PlayerSaveTags("economy", tags);
        PlayerSaveTags pets = new PlayerSaveTags("pets", tags);
        check(econ.supported() && econ.get("purse").isEmpty() && econ.keys().isEmpty(), "starts empty");
        econ.set("purse", "7.120");
        check("7.120".equals(econ.get("purse").orElse(null)) && tags.set.contains("arbor:economy:purse:7.120"), "stored as arbor:<mod>:<key>:<value>");
        econ.set("purse", "8.100");
        check("8.100".equals(econ.get("purse").orElse(null)) && tags.set.size() == 2, "a new value replaces the old tag: " + tags.set);
        econ.set("purse", "8.100");
        check(tags.set.size() == 2, "setting the same value again is a no-op");
        pets.set("purse", "other");
        check("8.100".equals(econ.get("purse").orElse(null)) && "other".equals(pets.get("purse").orElse(null)), "mods are separate");
        check(econ.keys().equals(Set.of("purse")) && tags.set.contains("hero"), "keys() lists only this mod; foreign tags untouched");
        econ.remove("purse");
        check(econ.get("purse").isEmpty() && tags.set.contains("arbor:pets:purse:other") && tags.set.contains("hero"), "remove touches only its own key");
        econ.set("purse", "1");
        econ.set("purse", null);
        check(econ.get("purse").isEmpty(), "set(null) removes");
        // a mod id that is a prefix of another does not see its tags
        PlayerSaveTags eco = new PlayerSaveTags("eco", tags);
        econ.set("a", "1");
        check(eco.keys().isEmpty() && eco.get("a").isEmpty(), "mod ids that share a prefix stay apart");
        // limits
        check(throwsIae(() -> econ.set("Bad Key", "1")) && throwsIae(() -> econ.set("", "1")) && throwsIae(() -> econ.get("a:b")), "bad keys refused");
        check(throwsIae(() -> econ.set("k", "a b")) && throwsIae(() -> econ.set("k", "a:b")) && throwsIae(() -> econ.set("k", "x".repeat(201))), "bad values refused");
        check(throwsIae(() -> new PlayerSaveTags("a:b", tags)), "mod id with ':' refused");
        for (int i = 0; econ.keys().size() < PlayerSaveTags.MAX_KEYS; i++) {
            econ.set("k" + i, "v");
        }
        check(throwsIae(() -> econ.set("one-more", "v")), "more than the key cap refused");
        econ.set("k0", "w");
        check("w".equals(econ.get("k0").orElse(null)), "an existing key can still change at the cap");
        // the game refuses a tag (1024 tags on the player): the old value stays, the caller hears of it
        FakeTags full = new FakeTags();
        PlayerSaveTags s = new PlayerSaveTags("economy", full);
        s.set("purse", "1.5");
        full.cap = full.set.size();
        try {
            s.set("purse", "2.6");
            check(false, "a refused tag throws");
        } catch (IllegalStateException e) {
            check("1.5".equals(s.get("purse").orElse(null)), "a refused tag throws and the old value stays");
        }
        // flush: the game's own request, best effort
        int[] flushed = {0};
        PlayerSaveTags f = new PlayerSaveTags("economy", new FakeTags(), () -> { flushed[0]++; return true; });
        check(f.flush() && flushed[0] == 1, "flush asks the game to write the player file");
        check(!new PlayerSaveTags("economy", new FakeTags(), () -> { throw new IllegalStateException("x"); }).flush(), "a flush that throws is false, not an exception");
        check(!new PlayerSaveTags("economy", new FakeTags()).flush(), "no flusher: false");
        // the API default for older contexts
        check(!dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED.supported()
                && dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED.get("x").isEmpty(), "UNSUPPORTED reads empty");
        try {
            dev.danielstephenson.arbor.api.PlayerSave.UNSUPPORTED.set("x", "1");
            check(false, "UNSUPPORTED write throws");
        } catch (UnsupportedOperationException e) {
            check(true, "UNSUPPORTED write throws");
        }
        if (failures > 0) {
            System.out.println(failures + " failure(s)");
            System.exit(1);
        }
        System.out.println("PlayerSaveTagsTest: PASS");
    }
}
