package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BossBar;
import dev.danielstephenson.arbor.api.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Boss bars on the game's own {@code ServerBossEvent}, driven by reflection. 26.3 names (javap):
 * {@code ServerBossEvent(UUID, Component, BossEvent$BossBarColor, BossEvent$BossBarOverlay)},
 * {@code setName(Component)}, {@code setProgress(float)}, {@code setColor(BossBarColor)},
 * {@code setOverlay(BossBarOverlay)}, {@code addPlayer(ServerPlayer)}, {@code removePlayer(ServerPlayer)},
 * {@code removeAllPlayers()}; both enums have constants named like the API's ({@code PINK},
 * {@code NOTCHED_6}). The game keeps the player objects of a bar in a set and sends them the add, update
 * and remove packets itself, so a vanilla client needs nothing. A player who leaves is taken out of every
 * bar (their connection is gone); a respawned player (a new object, same uuid) is added again.
 */
final class GameBossBars {
    private static final String EVENT = "net.minecraft.server.level.ServerBossEvent";
    private static final String COLOR = "net.minecraft.world.BossEvent$BossBarColor";
    private static final String OVERLAY = "net.minecraft.world.BossEvent$BossBarOverlay";

    private final Supplier<Object> server;
    private final Map<String, Bar> bars = new ConcurrentHashMap<>();

    GameBossBars(Supplier<Object> server) {
        this.server = server;
    }

    BossBar bar(String id) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("a boss bar needs an id");
        }
        Bar existing = bars.get(id);
        if (existing != null) {
            return existing;
        }
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        return bars.computeIfAbsent(id, k -> new Bar(k, s));
    }

    /** A player left: the game must not keep sending to a closed connection. */
    void playerLeft(Object serverPlayer) {
        for (Bar b : bars.values()) {
            b.drop(GameAccess.uuid(serverPlayer));
        }
    }

    /** A player respawned: same uuid, new object; every bar that showed them shows them again. */
    void playerRespawned(Object newPlayer) {
        UUID id = GameAccess.uuid(newPlayer);
        for (Bar b : bars.values()) {
            b.replace(id, newPlayer);
        }
    }

    int size() {
        return bars.size();
    }

    private final class Bar implements BossBar {
        private final String id;
        private final Object game;
        private final Map<UUID, Object> viewers = new ConcurrentHashMap<>();

        Bar(String id, Object server) {
            this.id = id;
            this.game = GameAccess.unchecked("ServerBossEvent", () -> Reflect.create(Reflect.gameClass(server, EVENT),
                    UUID.nameUUIDFromBytes(("arbor-bossbar:" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    GameAccess.text(server, ""), constant(server, COLOR, "WHITE"), constant(server, OVERLAY, "PROGRESS")));
        }

        @Override public String id() { return id; }

        @Override public BossBar title(String title) {
            GameAccess.unchecked("ServerBossEvent.setName", () -> Reflect.call(game, "setName", GameAccess.text(game, title)));
            return this;
        }

        @Override public BossBar progress(float progress) {
            float clamped = Math.max(0f, Math.min(1f, progress));
            GameAccess.unchecked("ServerBossEvent.setProgress", () -> Reflect.call(game, "setProgress", clamped));
            return this;
        }

        @Override public BossBar color(Color color) {
            GameAccess.unchecked("ServerBossEvent.setColor", () -> Reflect.call(game, "setColor", constant(game, COLOR, color.name())));
            return this;
        }

        @Override public BossBar style(Style style) {
            GameAccess.unchecked("ServerBossEvent.setOverlay", () -> Reflect.call(game, "setOverlay", constant(game, OVERLAY, style.name())));
            return this;
        }

        @Override public BossBar show(Player player) {
            replace(player.uuid(), player.handle());
            return this;
        }

        @Override public BossBar hide(Player player) {
            drop(player.uuid());
            return this;
        }

        @Override public BossBar showToAll() {
            for (Object p : GameAccess.players(server.get())) {
                replace(GameAccess.uuid(p), p);
            }
            return this;
        }

        @Override public BossBar hideFromAll() {
            for (UUID id : new ArrayList<>(viewers.keySet())) {
                drop(id);
            }
            return this;
        }

        @Override public void remove() {
            hideFromAll();
            bars.remove(id, this);
        }

        /** The player's current object is added; an older object of the same uuid is removed first. */
        void replace(UUID uuid, Object player) {
            Object old = viewers.put(uuid, player);
            if (old != null && old != player) {
                GameAccess.unchecked("ServerBossEvent.removePlayer", () -> Reflect.call(game, "removePlayer", old));
            }
            if (old != player) {
                GameAccess.unchecked("ServerBossEvent.addPlayer", () -> Reflect.call(game, "addPlayer", player));
            }
        }

        void drop(UUID uuid) {
            Object old = viewers.remove(uuid);
            if (old != null) {
                GameAccess.unchecked("ServerBossEvent.removePlayer", () -> Reflect.call(game, "removePlayer", old));
            }
        }
    }

    /** An enum constant of a game enum, by name. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object constant(Object gameObject, String enumClass, String name) throws ClassNotFoundException {
        return Enum.valueOf((Class<? extends Enum>) Reflect.gameClass(gameObject, enumClass), name);
    }
}
