package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModScreen;
import java.util.List;
import java.util.function.Supplier;

/**
 * Arbor's Mods screen and the "Mods" button that opens it. The button is added to the title screen and
 * the pause menu right after their {@code init()} built the vanilla widgets (hooks {@code title_screen_built}
 * and {@code pause_screen_built}), in the top-left corner where neither screen has a widget; the screen
 * itself is an ordinary {@link ModScreen}, built fresh on each open.
 */
final class ModsMenu {
    static final String LABEL = "Mods";
    private static final int BUTTON_WIDTH = 60;
    private static final int BUTTON_HEIGHT = 20;
    private static final int MARGIN = 4;
    /** Lines per list before it is cut ("... and N more"), so the screen fits a small window. */
    private static final int MAX_LINES = 6;

    private final ModRegistry registry;
    private final ClientAccess client;
    private final Supplier<List<String>> serverMods;
    private final Supplier<Boolean> serverHasArbor;

    ModsMenu(ModRegistry registry, ClientAccess client, Supplier<List<String>> serverMods,
             Supplier<Boolean> serverHasArbor) {
        this.registry = registry;
        this.client = client;
        this.serverMods = serverMods;
        this.serverHasArbor = serverHasArbor;
    }

    /** Hook {@code title_screen_built} / {@code pause_screen_built}: {@code screen} just finished its init(). */
    void addButton(Object screen, boolean pause) {
        try {
            if (pause && !Boolean.TRUE.equals(Reflect.call(screen, "showsPauseMenu"))) {
                return; // the pause screen without its menu: no widgets to sit beside
            }
            Object mc = client.minecraft();
            client.screens().addButton(screen, LABEL, MARGIN, MARGIN, BUTTON_WIDTH, BUTTON_HEIGHT,
                    () -> client.client(mc).openModsScreen());
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("could not add the Mods button: " + e);
        }
    }

    /** The screen: client mods, the server's mods when connected to an Arbor server, a Configure button per config screen. */
    ModScreen screen() {
        ModScreen.Builder b = ModScreen.builder("Arbor mods");
        List<ModRegistry.Info> mods = registry.mods();
        b.line("Client mods (" + mods.size() + ")");
        listed(b, mods.stream().map(ModRegistry.Info::line).toList());
        boolean connected = Boolean.TRUE.equals(serverHasArbor.get());
        ModLoader.log("mods screen: " + mods.size() + " client mod(s), "
                + (connected ? serverMods.get().size() + " server mod(s)" : "no Arbor server"));
        if (connected) {
            List<String> server = serverMods.get();
            b.line("Server mods (" + server.size() + ")");
            listed(b, server);
        } else {
            b.line("Server mods: not connected to an Arbor server");
        }
        for (ModRegistry.Info m : mods) {
            Supplier<ModScreen> config = registry.configScreen(m.id());
            if (config != null) {
                b.button("Configure " + m.name(), c -> {
                    ModLoader.log("mods screen: opening the config screen of " + m.id());
                    c.openScreen(config.get());
                });
            }
        }
        b.button("Done", Client::closeScreen);
        return b.build();
    }

    private static void listed(ModScreen.Builder b, List<String> lines) {
        for (int i = 0; i < lines.size() && i < MAX_LINES; i++) {
            b.line("  " + lines.get(i));
        }
        if (lines.size() > MAX_LINES) {
            b.line("  ... and " + (lines.size() - MAX_LINES) + " more");
        }
    }
}
