package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Sidebar;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * A sidebar for one player, by packets sent to that player's connection only: the shared scoreboard is
 * never touched, so other players keep seeing the shared sidebar (or none). 26.3 names (javap -p):
 * {@code ClientboundSetObjectivePacket(Objective, int)} (METHOD_ADD 0, METHOD_REMOVE 1, METHOD_CHANGE 2),
 * {@code ClientboundSetDisplayObjectivePacket(DisplaySlot, Objective)},
 * {@code ClientboundSetScorePacket(String owner, String objective, int, Optional display, Optional format)},
 * {@code ClientboundResetScorePacket(String owner, String objective)}, the public constructor
 * {@code Objective(Scoreboard, String, ObjectiveCriteria, Component, RenderType, boolean, NumberFormat)}
 * (building one registers nothing), {@code ServerPlayer.connection} and {@code send(Packet)}.
 * The client keeps its own scoreboard, so a rejoining player starts empty: state is keyed by the
 * connection object, which is new on every join and kept on respawn.
 */
final class PlayerSidebars {
    static final String OBJECTIVE = "arbor_psb";
    private static final String PROTOCOL = "net.minecraft.network.protocol.game.";
    private static final String SCORES = "net.minecraft.world.scores.";

    private final Map<Object, State> states = new WeakHashMap<>();

    /** The scoreboard of the player's level ({@code Entity.level()}, {@code Level.getScoreboard()}), the server's. */
    private static Object scoreboard(Object player) throws ReflectiveOperationException {
        return Reflect.call(Reflect.call(player, "level"), "getScoreboard");
    }

    private static final class State {
        String title = "";
        List<String> lines = new ArrayList<>();
        /** The lines the client has now. */
        List<String> sent = new ArrayList<>();
        boolean shown;
    }

    Sidebar of(Object player) {
        return new Sidebar() {
            @Override public Sidebar title(String title) {
                synchronized (PlayerSidebars.this) {
                    state(player).title = title == null ? "" : title;
                    refresh(player, false);
                }
                return this;
            }

            @Override public Sidebar lines(List<String> lines) {
                synchronized (PlayerSidebars.this) {
                    state(player).lines = new ArrayList<>(GameSidebar.unique(lines));
                    refresh(player, true);
                }
                return this;
            }

            @Override public void clear() {
                synchronized (PlayerSidebars.this) {
                    remove(player);
                }
            }
        };
    }

    private State state(Object player) {
        return states.computeIfAbsent(connection(player), c -> new State());
    }

    private static Object connection(Object player) {
        return GameAccess.unchecked("ServerPlayer.connection", () -> player.getClass().getField("connection").get(player));
    }

    /** Sends the objective (add the first time, change after), the display slot and, when asked, the lines. */
    private void refresh(Object player, boolean withLines) {
        State s = state(player);
        Object conn = connection(player);
        GameAccess.unchecked("per-player sidebar", () -> {
            Object objective = objective(player, s);
            boolean first = !s.shown;
            send(conn, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundSetObjectivePacket"),
                    objective, first ? 0 : 2));
            if (first) {
                send(conn, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundSetDisplayObjectivePacket"),
                        slot(player), objective));
                s.shown = true;
            }
            if (withLines || first) {
                sendLines(player, conn, s);
            }
            return null;
        });
    }

    /** Lines that are gone are reset, the others are sent with their score (top line highest). */
    private void sendLines(Object player, Object conn, State s) throws ReflectiveOperationException {
        Class<?> score = Reflect.gameClass(player, PROTOCOL + "ClientboundSetScorePacket");
        Class<?> reset = Reflect.gameClass(player, PROTOCOL + "ClientboundResetScorePacket");
        for (String name : s.sent) {
            if (!s.lines.contains(name)) {
                send(conn, Reflect.create(reset, name, OBJECTIVE));
            }
        }
        for (int i = 0; i < s.lines.size(); i++) {
            send(conn, Reflect.create(score, s.lines.get(i), OBJECTIVE, s.lines.size() - i,
                    Optional.empty(), Optional.empty()));
        }
        s.sent = new ArrayList<>(s.lines);
    }

    /** Removes the objective on the player's client and gives the slot back to the shared sidebar, if there is one. */
    private void remove(Object player) {
        Object conn = connection(player);
        State s = states.remove(conn);
        if (s == null || !s.shown) {
            return;
        }
        GameAccess.unchecked("per-player sidebar clear", () -> {
            Object objective = objective(player, s);
            send(conn, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundSetObjectivePacket"), objective, 1));
            Object shared = Reflect.call(scoreboard(player), "getObjective", GameSidebar.OBJECTIVE);
            if (shared != null) {
                send(conn, Reflect.create(Reflect.gameClass(player, PROTOCOL + "ClientboundSetDisplayObjectivePacket"),
                        slot(player), shared));
            }
            return null;
        });
    }

    /** A detached objective object with the player's title (never added to the scoreboard). */
    private Object objective(Object player, State s) throws ReflectiveOperationException {
        Object scoreboard = scoreboard(player);
        Class<?> criteria = Reflect.gameClass(player, SCORES + "criteria.ObjectiveCriteria");
        Class<?> render = Reflect.gameClass(player, SCORES + "criteria.ObjectiveCriteria$RenderType");
        Class<?> blank = Reflect.gameClass(player, "net.minecraft.network.chat.numbers.BlankFormat");
        return Reflect.create(Reflect.gameClass(player, SCORES + "Objective"), scoreboard, OBJECTIVE,
                criteria.getField("DUMMY").get(null), GameAccess.text(player, s.title),
                enumConstant(render, "INTEGER"), false, blank.getField("INSTANCE").get(null));
    }

    private static Object slot(Object player) throws ReflectiveOperationException {
        return enumConstant(Reflect.gameClass(player, SCORES + "DisplaySlot"), "SIDEBAR");
    }

    private static void send(Object connection, Object packet) throws ReflectiveOperationException {
        Reflect.call(connection, "send", packet);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumConstant(Class<?> type, String name) {
        return Enum.valueOf((Class<? extends Enum>) type, name);
    }
}
