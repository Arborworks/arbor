package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.AdvancementEarned;
import dev.danielstephenson.arbor.api.ServerStats;
import java.lang.reflect.Field;
import java.util.Optional;

/**
 * Round 4 server facts read from game objects: tick statistics and the advancement subjects. Names are
 * listed in docs/hooks.md (read with javap from the 26.3 server jar).
 */
final class ServerReach {
    /** The game keeps the last 100 tick times in a ring ({@code MinecraftServer.getTickTimesNanos}). */
    private static final int RING = 100;
    private static final int TPS_WINDOW = 20;
    private static volatile Field advancementsPlayer;

    private ServerReach() {}

    /** Statistics of a running {@code MinecraftServer}; {@code startedNanos} is when arbor first saw it start. */
    static ServerStats stats(Object server, long startedNanos) {
        if (server == null) {
            return new ServerStats(0, 0, 0, 0, 0);
        }
        return GameAccess.unchecked("server statistics", () -> {
            Object list = Reflect.call(server, "getPlayerList");
            int online = (Integer) Reflect.call(list, "getPlayerCount");
            int max = (Integer) Reflect.call(list, "getMaxPlayers");
            double rate = ((Float) Reflect.call(Reflect.call(server, "tickRateManager"), "tickrate")).doubleValue();
            double mspt = ((Long) Reflect.call(server, "getAverageTickTimeNanos")) / 1_000_000.0;
            long[] ring = (long[]) Reflect.call(server, "getTickTimesNanos");
            int count = (Integer) Reflect.call(server, "getTickCount");
            long sum = 0;
            int seen = 0;
            for (int i = 1; i <= TPS_WINDOW && i <= count; i++) {
                long t = ring[Math.floorMod(count - i, RING)];
                if (t > 0) {
                    sum += t;
                    seen++;
                }
            }
            double recentMs = seen == 0 ? 0 : sum / (double) seen / 1_000_000.0;
            double perTick = rate > 0 ? 1000.0 / rate : 50.0;
            double tps = rate <= 0 ? 0 : Math.min(rate, 1000.0 / Math.max(recentMs, perTick));
            long up = startedNanos == 0 ? 0 : Math.max(0, (System.nanoTime() - startedNanos) / 1_000_000_000L);
            return new ServerStats(tps, mspt, online, max, up);
        });
    }

    /** Subjects: the {@code PlayerAdvancements} and the {@code AdvancementHolder}; its {@code player} field is private. */
    static AdvancementEarned advancement(Object playerAdvancements, Object holder) {
        return GameAccess.unchecked("advancement event", () -> {
            Field f = advancementsPlayer;
            if (f == null) {
                f = playerAdvancements.getClass().getDeclaredField("player");
                f.setAccessible(true);
                advancementsPlayer = f;
            }
            Object serverPlayer = f.get(playerAdvancements);
            if (serverPlayer == null) {
                return null;
            }
            String id = String.valueOf(Reflect.call(holder, "id"));
            Optional<?> display = (Optional<?>) Reflect.call(Reflect.call(holder, "value"), "display");
            String title = display.isEmpty() ? ""
                    : String.valueOf(Reflect.call(Reflect.call(display.get(), "title"), "getString"));
            return new AdvancementEarned(Facades.player(serverPlayer), id, title);
        });
    }
}
