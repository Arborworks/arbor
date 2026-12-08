package dev.danielstephenson.mclathe.playtestprobe;

import dev.danielstephenson.mclathe.api.BlockEvent;
import dev.danielstephenson.mclathe.api.CancellableBlockEvent;
import dev.danielstephenson.mclathe.api.LatheMod;
import dev.danielstephenson.mclathe.api.Location;
import dev.danielstephenson.mclathe.api.ModContext;
import dev.danielstephenson.mclathe.api.ModLogger;
import dev.danielstephenson.mclathe.api.Player;
import dev.danielstephenson.mclathe.api.Server;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Playtester probe: writes {@code state.json} (every 10 ticks, atomically) and {@code events.jsonl}
 * into the directory named by {@code -Dmclathe.playtest.out=DIR}. Without that property it does nothing.
 *
 * <p>Read-only: it only observes what the public API reports and never cancels or changes anything.
 * Any failure is logged once and otherwise ignored, so the probe can never take the game down.
 */
public final class PlaytestProbe implements LatheMod {
    static final String PROPERTY = "mclathe.playtest.out";
    static final int STATE_EVERY_TICKS = 10;
    /** Blocks moved in one tick that count as a teleport (walking and falling stay below it). */
    static final double JUMP_BLOCKS = 5.0;

    private Path stateFile;
    private Path eventsFile;
    private ModLogger log;
    private String version;
    private boolean started;
    private boolean failureReported;
    private final Map<UUID, Location> lastSeen = new HashMap<>();

    @Override
    public String id() {
        return "playtest-probe";
    }

    @Override
    public void onLoad(ModContext context) {
        log = context.logger();
        String dir = System.getProperty(PROPERTY, "");
        if (dir.isBlank()) {
            log.info("off (no -D" + PROPERTY + ")");
            return;
        }
        try {
            Path out = Path.of(dir);
            Files.createDirectories(out);
            stateFile = out.resolve("state.json");
            eventsFile = out.resolve("events.jsonl");
        } catch (RuntimeException | IOException e) {
            log.warn("off: cannot use " + dir + ": " + e);
            return;
        }
        version = "mc-lathe " + context.gameVersion();
        writeState(null, false);
        var events = context.events();
        events.onServerStarted(server -> guard(() -> {
            started = true;
            event("server_started", server, null, "");
            writeState(server, true);
        }));
        events.onTick(server -> guard(() -> tick(server)));
        events.onPlayerJoin(player -> guard(() -> {
            Server s = context.server();
            lastSeen.put(player.uuid(), player.location());
            event("player_joined", s, player.location(), field("player", player.name())
                    + field("dimension", player.location().dimension()));
        }));
        events.onPlayerLeave(player -> guard(() -> {
            lastSeen.remove(player.uuid());
            event("player_left", context.server(), null, field("player", player.name()));
        }));
        events.onBlockBreak(e -> guard(() -> blockEvent("block_broken", context.server(), e)));
        events.onBeforeBlockPlace(e -> guard(() -> placed(context, e)));
        events.onChat(chat -> guard(() -> event("chat", context.server(), null,
                field("player", chat.player().name()) + field("text", chat.text()))));
        log.info("writing " + stateFile + " and " + eventsFile);
    }

    /** A placement is reported once the tick is over and nobody cancelled it. */
    private void placed(ModContext context, CancellableBlockEvent e) {
        context.scheduler().runLater(1, () -> guard(() -> {
            if (!e.isCancelled()) {
                blockEvent("block_placed", context.server(), e);
            }
        }));
    }

    private void blockEvent(String type, Server server, BlockEvent e) {
        event(type, server, null, field("player", e.player().name()) + ",\"x\":" + e.pos().x()
                + ",\"y\":" + e.pos().y() + ",\"z\":" + e.pos().z());
    }

    private void tick(Server server) {
        List<Player> players = server.players();
        for (Player p : players) {
            Location now = p.location();
            Location before = lastSeen.put(p.uuid(), now);
            if (before == null) {
                continue;
            }
            boolean otherDimension = !before.dimension().equals(now.dimension());
            double dx = now.x() - before.x();
            double dy = now.y() - before.y();
            double dz = now.z() - before.z();
            if (otherDimension || Math.sqrt(dx * dx + dy * dy + dz * dz) > JUMP_BLOCKS) {
                event("teleported", server, now, field("player", p.name()) + field("from", before.dimension())
                        + field("to", now.dimension()) + pos("from", before) + pos("to", now));
            }
        }
        if (server.tickCount() % STATE_EVERY_TICKS == 0) {
            writeState(server, started);
        }
    }

    private void writeState(Server server, boolean world) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"wallTimeMs\":").append(System.currentTimeMillis());
        sb.append(",\"version\":").append(str(version));
        sb.append(",\"screen\":").append(str(world ? "WORLD" : "LOADING"));
        sb.append(",\"world\":").append(world);
        if (world && server != null) {
            sb.append(",\"tick\":").append(server.tickCount());
            sb.append(",\"seed\":\"flat\"");
            List<Player> players = server.players();
            double x = 0;
            double y = 0;
            double z = 0;
            double yaw = 0;
            if (!players.isEmpty()) {
                Location l = players.get(0).location();
                x = l.x();
                y = l.y();
                z = l.z();
                yaw = l.yaw();
            }
            sb.append(",\"player\":{\"x\":").append(num(x)).append(",\"y\":").append(num(y))
                    .append(",\"z\":").append(num(z)).append(",\"yawDeg\":").append(num(yaw)).append('}');
            sb.append(",\"players\":[");
            for (int i = 0; i < players.size(); i++) {
                Location l = players.get(i).location();
                sb.append(i == 0 ? "" : ",").append("{\"name\":").append(str(players.get(i).name()))
                        .append(",\"dimension\":").append(str(l.dimension())).append(",\"x\":").append(num(l.x()))
                        .append(",\"y\":").append(num(l.y())).append(",\"z\":").append(num(l.z())).append('}');
            }
            sb.append(']');
        }
        sb.append('}');
        try {
            Path tmp = stateFile.resolveSibling("state.json.tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            failed(e);
        }
    }

    /** {@code extra} is zero or more {@code ,"key":value} fragments. */
    private void event(String type, Server server, Location at, String extra) {
        StringBuilder sb = new StringBuilder("{\"type\":").append(str(type));
        sb.append(",\"tick\":").append(server == null ? 0 : server.tickCount());
        sb.append(",\"wallTimeMs\":").append(System.currentTimeMillis());
        if (at != null) {
            sb.append(",\"x\":").append(num(at.x())).append(",\"y\":").append(num(at.y()))
                    .append(",\"z\":").append(num(at.z()));
        }
        sb.append(extra).append("}\n");
        try {
            Files.writeString(eventsFile, sb.toString(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            failed(e);
        }
    }

    private void guard(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    private void failed(Exception e) {
        if (!failureReported) {
            failureReported = true;
            log.warn("probe write failed, ignoring from now on: " + e);
        }
    }

    private static String field(String key, String value) {
        return "," + str(key) + ":" + str(value);
    }

    private static String pos(String prefix, Location l) {
        return ",\"" + prefix + "X\":" + num(l.x()) + ",\"" + prefix + "Y\":" + num(l.y())
                + ",\"" + prefix + "Z\":" + num(l.z());
    }

    private static String num(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    private static String str(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
