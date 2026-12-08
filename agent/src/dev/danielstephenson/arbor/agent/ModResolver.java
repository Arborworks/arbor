package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ModDependency;
import dev.danielstephenson.arbor.api.ModInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Decides which mods load and in what order. Pure logic (no class loading): a duplicate id, a too-new
 * {@code requires-arbor}, a missing or too-old dependency (also one that was itself rejected) and a
 * dependency cycle each reject that mod with one log line; everyone else is returned with dependencies
 * first, ties broken by id.
 */
final class ModResolver {
    /** A mod to consider; {@code source} is whatever the caller needs back (the jar, the instance). */
    record Candidate(ModInfo info, Object source) {
        String id() { return info.id(); }
    }

    private ModResolver() {}

    static List<Candidate> resolve(List<Candidate> all, String arborVersion, Consumer<String> log) {
        Map<String, Candidate> alive = new LinkedHashMap<>();
        for (Candidate c : all) {
            if (alive.containsKey(c.id())) {
                log.accept("mod " + c.id() + " not loaded: duplicate id (version " + c.info().version()
                        + "; already using version " + alive.get(c.id()).info().version() + ")");
            } else if (c.info().requiresArbor() != null && Versions.compare(c.info().requiresArbor(), arborVersion) > 0) {
                log.accept("mod " + c.id() + " not loaded: needs Arbor " + c.info().requiresArbor()
                        + " or newer, this is " + arborVersion);
            } else {
                alive.put(c.id(), c);
            }
        }
        boolean changed = true;
        while (changed) {
            changed = rejectUnmetDependencies(alive, log);
            if (!changed) {
                changed = rejectCycles(alive, log);
            }
        }
        for (Candidate c : alive.values()) { // present but older than an optional minimum: loads, but say so
            for (ModDependency d : c.info().optionalDepends()) {
                Candidate have = alive.get(d.id());
                if (have != null && d.minVersion() != null && Versions.compare(have.info().version(), d.minVersion()) < 0) {
                    log.accept("mod " + c.id() + ": optional dependency " + d + " is only version " + have.info().version());
                }
            }
        }
        return order(alive);
    }

    private static boolean rejectUnmetDependencies(Map<String, Candidate> alive, Consumer<String> log) {
        for (Candidate c : alive.values()) {
            for (ModDependency d : c.info().depends()) {
                Candidate have = alive.get(d.id());
                String problem = have == null ? "missing dependency " + d.id()
                        : d.minVersion() != null && Versions.compare(have.info().version(), d.minVersion()) < 0
                        ? "dependency " + d + " is only version " + have.info().version() : null;
                if (problem != null) {
                    log.accept("mod " + c.id() + " not loaded: " + problem);
                    alive.remove(c.id());
                    return true; // others may have depended on it: look again
                }
            }
        }
        return false;
    }

    /** Edges that order loading: required dependencies, and optional ones that are present. */
    private static Set<String> edges(Candidate c, Map<String, Candidate> alive) {
        Set<String> out = new TreeSet<>();
        for (ModDependency d : c.info().depends()) {
            out.add(d.id());
        }
        for (ModDependency d : c.info().optionalDepends()) {
            if (alive.containsKey(d.id())) {
                out.add(d.id());
            }
        }
        return out;
    }

    private static boolean rejectCycles(Map<String, Candidate> alive, Consumer<String> log) {
        Set<String> stuck = new TreeSet<>(alive.keySet());
        for (boolean shrunk = true; shrunk; ) { // Kahn: peel off whatever can load
            shrunk = false;
            for (String id : new ArrayList<>(stuck)) {
                if (edges(alive.get(id), alive).stream().noneMatch(stuck::contains)) {
                    stuck.remove(id);
                    shrunk = true;
                }
            }
        }
        List<String> cyclic = new ArrayList<>();
        for (String id : stuck) {
            if (reaches(id, id, alive, new HashSet<>())) {
                cyclic.add(id);
            }
        }
        if (cyclic.isEmpty()) {
            return false; // whatever is left only waits on a cycle member, handled once that one is gone
        }
        for (String id : cyclic) {
            log.accept("mod " + id + " not loaded: dependency cycle between " + String.join(", ", cyclic));
            alive.remove(id);
        }
        return true;
    }

    private static boolean reaches(String from, String target, Map<String, Candidate> alive, Set<String> seen) {
        for (String next : edges(alive.get(from), alive)) {
            if (next.equals(target)) {
                return true;
            }
            if (alive.containsKey(next) && seen.add(next) && reaches(next, target, alive, seen)) {
                return true;
            }
        }
        return false;
    }

    /** Dependencies first; among those ready, the smallest id first (stable for the same set of mods). */
    private static List<Candidate> order(Map<String, Candidate> alive) {
        List<Candidate> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        List<String> pending = new ArrayList<>(alive.keySet());
        pending.sort(Comparator.naturalOrder());
        while (!pending.isEmpty()) {
            String next = null;
            for (String id : pending) {
                if (done.containsAll(edges(alive.get(id), alive))) {
                    next = id;
                    break;
                }
            }
            if (next == null) {
                throw new IllegalStateException("unresolved mods after cycle removal: " + pending);
            }
            pending.remove(next);
            done.add(next);
            out.add(alive.get(next));
        }
        return out;
    }
}
