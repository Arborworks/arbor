package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Which hook table goes with which game version. A version that is not listed gets no hooks at
 * all: the game runs unchanged. Adding a version = verify every hook with javap on its jars
 * (docs/hooks.md), add its tables here, run check.sh against its server jar.
 */
final class HookTables {
    record Table(String name, List<HookPoint> hooks) {}

    private static final Map<String, Map<Side, Table>> BY_VERSION = Map.of(
            "26.3", Map.of(
                    Side.SERVER, new Table("server-26.3", HookPoint.SERVER_26_3),
                    Side.CLIENT, new Table("client-26.3", HookPoint.CLIENT_26_3)),
            // SPIKE: 26.4 (docs/spike-26.4.md).
            "26.4", Map.of(
                    Side.SERVER, new Table("server-26.4", HookPoint.SERVER_26_4),
                    Side.CLIENT, new Table("client-26.4", HookPoint.CLIENT_26_4)));

    private HookTables() {}

    static Optional<Table> forVersion(String version, Side side) {
        Map<Side, Table> tables = version == null ? null : BY_VERSION.get(version);
        return tables == null ? Optional.empty() : Optional.ofNullable(tables.get(side));
    }

    /** The supported versions, sorted, for log lines. */
    static String supported() {
        return String.join(", ", new TreeSet<>(BY_VERSION.keySet()));
    }
}
