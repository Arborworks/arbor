package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiHandle;
import dev.danielstephenson.arbor.api.UiScreen;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * "Match this server's mods": the diff between the server's client set and this client's (missing / different /
 * extra, plain wording), a warning that mods are code, and the one-click fix that downloads the server's jars into
 * {@code mods-staged/} (hash-verified) and applies them at the next launch (docs/mod-set-sync.md, section 4).
 * The screen is a {@link UiScreen}; progress replaces its tree from the download thread.
 */
final class ModSyncScreen {
    private static final String GRAY = "§7";
    private static final String GREEN = "§a";
    private static final String YELLOW = "§e";
    private static final String RED = "§c";
    private static final String GOLD = "§6";
    static final int LISTED = 8;

    private final ModSync sync;
    private final ModStage.Fetcher fetcher;
    private final Supplier<String> host;
    private final AtomicReference<UiHandle> handle = new AtomicReference<>();
    private volatile boolean busy;

    ModSyncScreen(ModSync sync, ModStage.Fetcher fetcher, Supplier<String> host) {
        this.sync = sync;
        this.fetcher = fetcher;
        this.host = host;
    }

    /** Opens the screen on {@code client}. */
    void open(Client client) {
        ModSet.Message server = sync.lastServer();
        ModSet.Diff diff = sync.lastDiff();
        if (server == null || diff == null) {
            return;
        }
        String joinedHost = host.get(); // fixed now: a later reconnect must not change where this screen's downloads come from
        UiScreen screen = UiScreen.builder("Match the server's mods")
                .root(diffTree(server, diff, joinedHost))
                .onClick("match", (c, state) -> stage(server, diff, state.flag("exact"), joinedHost))
                .onClick("close", (c, state) -> c.closeScreen())
                .build();
        handle.set(client.openScreen(screen));
        ModLoader.log("modsync: match screen opened: " + diff.summary());
    }

    private static void section(List<Node> out, String color, String title, List<String> lines) {
        if (lines.isEmpty()) {
            return;
        }
        out.add(Ui.label(color + title + " (" + lines.size() + ")"));
        for (int i = 0; i < Math.min(lines.size(), LISTED); i++) {
            out.add(Ui.label(GRAY + "  " + lines.get(i)));
        }
        if (lines.size() > LISTED) {
            out.add(Ui.label(GRAY + "  and " + (lines.size() - LISTED) + " more"));
        }
    }

    /** The diff, as the screen shows it (also used by tests). */
    static Node diffTree(ModSet.Message server, ModSet.Diff diff, String host) {
        List<Node> rows = new ArrayList<>();
        rows.add(Ui.label(GRAY + "Server set " + server.fingerprint() + "  (policy: " + (server.policy().isEmpty() ? "warn" : server.policy()) + ")"));
        List<String> missing = diff.missing().stream().map(e -> e.id() + " " + e.version()).toList();
        List<String> different = diff.different().stream().map(c -> c.server().id() + ": yours " + c.client().version()
                + ", server " + c.server().version() + (c.sameVersion() ? " (same version, other file)" : "")).toList();
        List<String> extra = diff.extra().stream().map(e -> e.id() + " " + e.version() + " (not on the server)").toList();
        section(rows, RED, "Missing", missing);
        section(rows, YELLOW, "Different", different);
        section(rows, GRAY, "Extra", extra);
        List<String> hosts = sources(server, diff, host);
        rows.add(Ui.label(hosts.isEmpty() ? RED + "No download address was given for these mods"
                : GRAY + "Downloads from: " + String.join(", ", hosts)));
        rows.add(Ui.label(GOLD + "Mods are code. Only match servers you trust."));
        rows.add(Ui.label(GRAY + "Nothing changes while the game runs; the jars are checked"));
        rows.add(Ui.label(GRAY + "against the server's hashes, applied next launch (backup kept)."));
        if (!diff.extra().isEmpty()) {
            rows.add(Ui.toggle("exact", "Also move my extra mods aside (kept in mods-disabled)", false));
        }
        rows.add(Ui.row(Ui.button("match", "Download and apply at next launch").width(190), Ui.button("close", "Not now").width(80)));
        return Ui.column(rows.toArray(Node[]::new));
    }

    /** The hosts the missing and different jars would be downloaded from (mirror addresses and the server's own), sorted. */
    static List<String> sources(ModSet.Message server, ModSet.Diff diff, String host) {
        List<ModSet.Entry> need = new ArrayList<>(diff.missing());
        diff.different().forEach(c -> need.add(c.server()));
        java.util.TreeSet<String> hosts = new java.util.TreeSet<>();
        for (ModSet.Entry e : need) {
            for (String url : ModStage.urls(e, server.http(), host)) {
                try {
                    String h = java.net.URI.create(url).getHost();
                    hosts.add(h == null ? "an unreadable address" : h);
                } catch (IllegalArgumentException bad) {
                    hosts.add("an unreadable address");
                }
            }
        }
        return List.copyOf(hosts);
    }

    private void stage(ModSet.Message server, ModSet.Diff diff, boolean exact, String joinedHost) {
        if (busy) {
            return;
        }
        busy = true;
        Thread t = new Thread(() -> {
            List<String> done = new ArrayList<>();
            try {
                show(done, "Downloading...", false);
                ModStage.stage(sync.gameDir(), server, diff, exact, joinedHost, fetcher, line -> {
                    ModLoader.log("modsync: " + line);
                    done.add(line);
                    show(done, "Downloading...", false);
                });
                show(done, GREEN + "Done. Restart the game to switch to the server's mods.", true);
            } catch (IOException | RuntimeException e) {
                ModLoader.log("modsync: staging failed: " + e.getMessage());
                show(done, RED + "Nothing was changed. " + e.getMessage(), true);
            } finally {
                busy = false;
            }
        }, "arbor-modsync-stage");
        t.setDaemon(true);
        t.start();
    }

    private void show(List<String> lines, String headline, boolean finished) {
        UiHandle h = handle.get();
        if (h == null) {
            return;
        }
        List<Node> rows = new ArrayList<>();
        rows.add(Ui.label(headline));
        List<String> tail = lines.size() > 10 ? lines.subList(lines.size() - 10, lines.size()) : new ArrayList<>(lines);
        for (String l : tail) {
            rows.add(Ui.label(GRAY + "  " + l));
        }
        rows.add(Ui.button("close", finished ? "Close" : "Close (the download continues)").width(190));
        h.replaceRoot(Ui.column(rows.toArray(Node[]::new)));
    }
}
