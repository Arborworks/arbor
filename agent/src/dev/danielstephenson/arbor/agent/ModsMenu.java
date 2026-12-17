package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModScreen;
import dev.danielstephenson.arbor.api.ScreenBuildContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * Arbor's Mods screen and the "Mods" button that opens it. The button is added to the title screen and
 * the pause menu right after their {@code init()} built the vanilla widgets (hooks {@code title_screen_built}
 * and {@code pause_screen_built}), in the top-left corner through {@link ScreenHooks} (the same path mods use);
 * the screen itself is an ordinary {@link ModScreen}, built fresh on each open.
 */
final class ModsMenu {
    static final String LABEL = "Mods";
    private static final int BUTTON_WIDTH = 76;

    private final ModRegistry registry;
    private final ClientAccess client;
    private final Supplier<List<String>> serverMods;
    private final Supplier<Boolean> serverHasArbor;
    private final TreeTheme theme;
    private final Supplier<ModSync> modSync;
    private final ModStage.Fetcher fetcher = ModStage.httpFetcher();

    ModsMenu(ModRegistry registry, ClientAccess client, Supplier<List<String>> serverMods,
             Supplier<Boolean> serverHasArbor, TreeTheme theme, Supplier<ModSync> modSync) {
        this.theme = theme;
        this.modSync = modSync;
        this.registry = registry;
        this.client = client;
        this.serverMods = serverMods;
        this.serverHasArbor = serverHasArbor;
    }

    /** Hook {@code title_screen_built} / {@code pause_screen_built}: {@code screen} just finished its init(). */
    void addButton(ScreenHooks.Build build, boolean pause) {
        try {
            if (pause && !Boolean.TRUE.equals(Reflect.call(build.screen(), "showsPauseMenu"))) {
                return; // the pause screen without its menu: no widgets to sit beside
            }
            build.addButton(label(), ScreenBuildContext.Corner.TOP_LEFT, BUTTON_WIDTH, c -> c.openModsScreen());
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not add the Mods button: " + e);
        }
    }

    /** The server's hello arrived: a toast says this is an Arbor server and which mods it runs. */
    void serverJoined(List<String> server) {
        String body = server.isEmpty() ? "No server mods" : shorten(server.size() + " mod(s): " + String.join(", ", server));
        ModLoader.log("joined an Arbor server: toast \"" + body + "\"");
        try {
            client.toast("Arbor server", body);
        } catch (RuntimeException e) {
            ModLoader.log("could not show the Arbor server toast: " + e);
        }
    }

    /** The button's label: "Mods (N)", with a red "!" when a mod was found but not loaded. */
    String label() {
        String label = LABEL + " (" + registry.mods().size() + ")";
        return registry.notLoaded().isEmpty() ? label : label + " \u00a7c!";
    }

    /**
     * The screen: client mods (name, version, id), the mods that were found but not loaded and why, the
     * server's mods when connected to an Arbor server, a Configure button per config screen and a button
     * that opens the mods folder. The column scrolls when it is taller than the window; Done stays in view.
     */
    ModScreen screen() {
        ModScreen.Builder b = ModScreen.builder("Arbor mods");
        b.line(GRAY + "Arbor " + Versions.ARBOR);
        List<ModRegistry.Info> mods = registry.mods();
        b.line(YELLOW + "Client mods (" + mods.size() + ")");
        if (mods.isEmpty()) {
            b.line(GRAY + "None yet. Put mod jars in the mods folder and restart.");
        }
        listed(b, mods.stream().map(ModsMenu::entry).toList());
        List<ModRegistry.NotLoaded> problems = registry.notLoaded();
        if (!problems.isEmpty()) {
            b.line(RED + "Not loaded (" + problems.size() + ")");
            listed(b, problems.stream().map(p -> p.id() + GRAY + "  " + shorten(p.reason())).toList());
        }
        boolean connected = Boolean.TRUE.equals(serverHasArbor.get());
        ModLoader.log("mods screen: " + mods.size() + " client mod(s), "
                + (connected ? serverMods.get().size() + " server mod(s)" : "no Arbor server")
                + (problems.isEmpty() ? "" : ", " + problems.size() + " not loaded"));
        if (connected) {
            List<String> server = serverMods.get();
            b.line(YELLOW + "On this server (" + server.size() + ")");
            listed(b, server);
            List<String> notes = registry.serverSettingNotes();
            if (!notes.isEmpty()) {
                b.line(YELLOW + "Settings from this server (" + notes.size() + ")");
                listed(b, notes);
            }
        } else {
            b.line(GRAY + "Not connected to an Arbor server");
        }
        modSetSection(b);
        for (ModRegistry.Info m : mods) {
            Supplier<ModScreen> config = registry.configScreen(m.id());
            if (config != null) {
                b.button("Configure " + m.name(), c -> {
                    ModLoader.log("mods screen: opening the config screen of " + m.id());
                    c.openScreen(config.get());
                });
            }
        }
        Path dir = registry.modsDir();
        if (dir != null) {
            b.button("Open mods folder", c -> openFolder(dir));
        }
        if (dir != null) {
            b.button("Save a report", c -> {
                try {
                    Path zip = SupportReport.create(registry, "CLIENT");
                    ModLoader.log("mods screen: saved the report " + SupportReport.shown(zip));
                    c.showMessage("[Arbor] Report saved: " + SupportReport.shown(zip)
                            + " in the game folder. Names, addresses and tokens were removed; read it before you send it.");
                } catch (IOException | RuntimeException e) {
                    ModLoader.log("mods screen: could not save the report: " + e);
                    c.showMessage("[Arbor] Could not save the report: " + e.getMessage());
                }
            });
        }
        // Last, so the mod rows and their Configure buttons keep their places
        b.button(themeLabel(), this::toggleTheme);
        b.footerButton("Done", Client::closeScreen);
        return b.build();
    }

    /** The theme button's label: "Tree theme: On" or "Tree theme: Off". */
    String themeLabel() {
        return "Tree theme: " + (theme.enabled() ? "On" : "Off");
    }

    /** Flips the theme, saves it, shows this screen again with the new label and reloads the resources. */
    private void toggleTheme(Client c) {
        theme.setEnabled(!theme.enabled());
        c.closeScreen(); // back to the parent first, so Done does not return to this screen's stale label
        c.openScreen(screen());
        theme.reload(client.minecraft());
    }

    /** The mod set status (docs/mod-set-sync.md): same as the server, or what differs with the one-click fix; apply results. */
    private void modSetSection(ModScreen.Builder b) {
        ModSync sync = modSync.get();
        if (sync == null || sync.side() != dev.danielstephenson.arbor.api.Side.CLIENT) {
            return;
        }
        b.line(GRAY + "Mod set fingerprint " + sync.fingerprint());
        if (!sync.applyNote().isEmpty()) {
            b.line(sync.applyNote().startsWith("applied") ? GREEN + "Applied the server's mod set at this launch"
                    : RED + shorten(sync.applyNote()));
        }
        if (java.nio.file.Files.isRegularFile(sync.gameDir().resolve("mods-staged").resolve("pending.json"))) {
            b.line(YELLOW + "A staged mod set is applied the next time the game starts");
        }
        ModSet.Message server = sync.lastServer();
        ModSet.Diff diff = sync.lastDiff();
        if (server == null || diff == null) {
            return;
        }
        if (diff.matches()) {
            b.line(GREEN + "Same mods as the server (" + server.fingerprint() + ")");
            return;
        }
        int changes = diff.missing().size() + diff.different().size() + diff.extra().size();
        b.line(YELLOW + "Your mods differ from the server's (" + changes + " change" + (changes == 1 ? "" : "s") + ")");
        b.button("Match the server's mods...", c -> new ModSyncScreen(sync, fetcher, sync::serverHost).open(c));
    }

    private static final String GREEN = "\u00a7a";
    private static final String GRAY = "\u00a77";
    private static final String YELLOW = "\u00a7e";
    private static final String RED = "\u00a7c";
    private static final String RESET = "\u00a7r";
    private static final int REASON_MAX = 70;

    /** "Name v1.2 (id)": the version and the id are grey and left out when unknown or equal to the name. */
    static String entry(ModRegistry.Info m) {
        StringBuilder b = new StringBuilder(m.name()).append(GRAY);
        if (!m.version().isEmpty()) {
            b.append("  v").append(m.version());
        }
        if (!m.name().equals(m.id())) {
            b.append("  ").append(m.id());
        }
        return b.append(RESET).toString();
    }

    static String shorten(String reason) {
        String r = reason == null ? "" : reason.strip();
        return r.length() <= REASON_MAX ? r : r.substring(0, REASON_MAX - 3) + "...";
    }

    /** Opens {@code dir} in the system file browser the way the game's resource pack screen does. */
    private void openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
            ClassLoader game = client.minecraft().getClass().getClassLoader();
            Class<?> blaze = Class.forName("com.mojang.blaze3d.Blaze3D", true, game);
            blaze.getMethod("openPath", Path.class).invoke(null, dir);
            ModLoader.log("mods screen: opened the mods folder " + dir);
        } catch (IOException | ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("mods screen: could not open the mods folder " + dir + ": " + e);
        }
    }

    /** Every mod gets a line; a long list scrolls (the column scrolls with the mouse wheel). */
    private static void listed(ModScreen.Builder b, List<String> lines) {
        for (String line : lines) {
            b.line("  " + line);
        }
    }
}
