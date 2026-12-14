package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Sidebar;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The sidebar on the game's scoreboard, by reflection. 26.3 names (javap): {@code MinecraftServer.getScoreboard()},
 * {@code Scoreboard.getObjective(String)}, {@code addObjective(String, ObjectiveCriteria, Component,
 * ObjectiveCriteria$RenderType, boolean, NumberFormat)}, {@code setDisplayObjective(DisplaySlot, Objective)},
 * {@code removeObjective(Objective)}, {@code getOrCreatePlayerScore(ScoreHolder, Objective)} ->
 * {@code ScoreAccess.set(int)}, {@code resetSinglePlayerScore(ScoreHolder, Objective)}, {@code Objective.setDisplayName(Component)},
 * {@code ScoreHolder.forNameOnly(String)} (static), constants {@code ObjectiveCriteria.DUMMY},
 * {@code ObjectiveCriteria$RenderType.INTEGER}, {@code DisplaySlot.SIDEBAR}, {@code BlankFormat.INSTANCE}
 * (a number format that prints nothing, so only the text shows). The game sends every change to the
 * players itself (and the whole scoreboard to players who join), so a vanilla client needs nothing.
 * A line is a score holder named by its text, with the score counting down from the top, which is how
 * the game orders the sidebar.
 */
final class GameSidebar implements Sidebar {
    static final String OBJECTIVE = "arbor_sidebar";
    private static final String SCORES = "net.minecraft.world.scores.";

    private final Supplier<Object> server;
    private String title = "";
    /** Line names now in the objective (padded to be unique), with the holder object. */
    private final Map<String, Object> holders = new LinkedHashMap<>();

    GameSidebar(Supplier<Object> server) {
        this.server = server;
    }

    @Override
    public synchronized Sidebar title(String title) {
        this.title = title == null ? "" : title;
        Object objective = objective();
        GameAccess.unchecked("Objective.setDisplayName", () ->
                Reflect.call(objective, "setDisplayName", GameAccess.text(objective, this.title)));
        show(objective);
        return this;
    }

    @Override
    public synchronized Sidebar lines(List<String> lines) {
        Object objective = objective();
        Object scoreboard = scoreboard();
        List<String> names = unique(lines);
        GameAccess.unchecked("sidebar lines", () -> {
            Class<?> holder = Reflect.gameClass(objective, SCORES + "ScoreHolder");
            // lines that are gone: reset their score (that removes them from the sidebar)
            for (var it = holders.entrySet().iterator(); it.hasNext();) {
                var e = it.next();
                if (!names.contains(e.getKey())) {
                    Reflect.call(scoreboard, "resetSinglePlayerScore", e.getValue(), objective);
                    it.remove();
                }
            }
            for (int i = 0; i < names.size(); i++) {
                Object h = holders.computeIfAbsent(names.get(i), n -> {
                    try {
                        return Reflect.call(holder, "forNameOnly", n);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                });
                Object access = Reflect.call(scoreboard, "getOrCreatePlayerScore", h, objective);
                Reflect.call(access, "set", names.size() - i);
            }
            return null;
        });
        show(objective);
        return this;
    }

    @Override
    public synchronized void clear() {
        Object s = server.get();
        if (s == null) {
            return;
        }
        Object scoreboard = scoreboard();
        GameAccess.unchecked("sidebar clear", () -> {
            Object objective = Reflect.call(scoreboard, "getObjective", OBJECTIVE);
            if (objective != null) {
                Reflect.call(scoreboard, "setDisplayObjective", slot(objective), null);
                Reflect.call(scoreboard, "removeObjective", objective);
            }
            return null;
        });
        holders.clear();
    }

    /**
     * At server start: removes an {@value #OBJECTIVE} objective left in {@code scoreboard.dat} by a run that did not
     * stop cleanly (a crash, or an autosave while a sidebar showed and then a kill), so no mod's old lines come back
     * and a world never keeps Arbor's objective. True when one was removed.
     */
    synchronized boolean removeStale() {
        Object scoreboard = scoreboard();
        boolean removed = GameAccess.unchecked("sidebar stale check", () -> {
            Object objective = Reflect.call(scoreboard, "getObjective", OBJECTIVE);
            if (objective == null) {
                return false;
            }
            Reflect.call(scoreboard, "setDisplayObjective", slot(objective), null);
            Reflect.call(scoreboard, "removeObjective", objective);
            return true;
        });
        holders.clear();
        return removed;
    }

    /** Equal lines get trailing spaces so each is its own score holder; at most 15 are shown by the game. */
    static List<String> unique(List<String> lines) {
        List<String> names = new ArrayList<>();
        for (String line : lines) {
            String n = line == null ? " " : line;
            while (names.contains(n)) {
                n += " ";
            }
            names.add(n);
        }
        return names;
    }

    private Object scoreboard() {
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        return GameAccess.unchecked("MinecraftServer.getScoreboard", () -> Reflect.call(s, "getScoreboard"));
    }

    /** The objective, made if it is not there (it may also be left over from a crashed run: then it is reused). */
    private Object objective() {
        Object scoreboard = scoreboard();
        return GameAccess.unchecked("Scoreboard.addObjective", () -> {
            Object existing = Reflect.call(scoreboard, "getObjective", OBJECTIVE);
            if (existing != null) {
                return existing;
            }
            Class<?> criteria = Reflect.gameClass(scoreboard, SCORES + "criteria.ObjectiveCriteria");
            Class<?> render = Reflect.gameClass(scoreboard, SCORES + "criteria.ObjectiveCriteria$RenderType");
            Class<?> blank = Reflect.gameClass(scoreboard, "net.minecraft.network.chat.numbers.BlankFormat");
            return Reflect.call(scoreboard, "addObjective", OBJECTIVE, criteria.getField("DUMMY").get(null),
                    GameAccess.text(scoreboard, title), enumConstant(render, "INTEGER"), false,
                    blank.getField("INSTANCE").get(null));
        });
    }

    private void show(Object objective) {
        Object scoreboard = scoreboard();
        GameAccess.unchecked("Scoreboard.setDisplayObjective", () ->
                Reflect.call(scoreboard, "setDisplayObjective", slot(objective), objective));
    }

    private static Object slot(Object gameObject) throws ReflectiveOperationException {
        return enumConstant(Reflect.gameClass(gameObject, SCORES + "DisplaySlot"), "SIDEBAR");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumConstant(Class<?> type, String name) {
        return Enum.valueOf((Class<? extends Enum>) type, name);
    }
}
