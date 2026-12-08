package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.PlayerMove;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Finds players who are in another block than last time, from the server tick (no per-packet hook:
 * the game moves players from several places, e.g. movement packets, teleports, vehicles). Every
 * {@link Events#MOVE_CHECK_TICKS} ticks it reads each player's location and reports the ones whose block
 * position or dimension differs from what it saw before; the first look after joining is reported
 * with an empty {@code from}. It does nothing while nobody listens.
 */
final class PlayerMoves {
    private record Seen(Location location, int x, int y, int z) {
        static Seen of(Location l) {
            var p = l.blockPos();
            return new Seen(l, p.x(), p.y(), p.z());
        }

        boolean sameBlock(Seen o) {
            return location.dimension().equals(o.location.dimension()) && x == o.x && y == o.y && z == o.z;
        }
    }

    private final Map<UUID, Seen> seen = new ConcurrentHashMap<>();

    /** Called on every server tick with the running tick count; {@code players} are the game's player objects. */
    void tick(long tick, java.util.List<Object> players, Consumer<PlayerMove> report,
              java.util.function.Function<Object, dev.danielstephenson.arbor.api.Player> facade) {
        if (tick % Events.MOVE_CHECK_TICKS != 0) {
            return;
        }
        for (Object handle : players) {
            try {
                UUID id = GameAccess.uuid(handle);
                Location now = GameAccess.location(handle);
                Seen current = Seen.of(now);
                Seen before = seen.put(id, current);
                if (before == null || !before.sameBlock(current)) {
                    report.accept(new PlayerMove(facade.apply(handle),
                            Optional.ofNullable(before).map(Seen::location), now));
                }
            } catch (RuntimeException e) {
                throw new IllegalStateException("player move check failed: " + e, e);
            }
        }
    }

    void left(UUID id) {
        seen.remove(id);
    }
}
