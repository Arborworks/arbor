package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.ModScreen;
import java.io.IOException;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The config screen the Mods screen makes for a mod that has a config file and registered no screen of
 * its own: one edit box per property (the keys in the file and the keys the mod asked for), a Save
 * button that writes {@code config/<id>.properties} through {@link PropertiesConfig#save} and then calls
 * {@link ArborMod#onConfigChanged}, and Back. Built from the {@link ModScreen} API, so the widgets are
 * the ones {@link ClientScreens} makes (game {@code EditBox} and {@code Button}).
 */
final class ConfigScreens {
    private static final String YELLOW = "\u00a7e";
    private static final String GOLD = "\u00a76";
    private static final String GRAY = "\u00a77";
    private static final String RESET = "\u00a7r";

    private ConfigScreens() {}

    static Supplier<ModScreen> auto(ArborMod mod, String id, String name, PropertiesConfig config, ModLogger log) {
        return () -> {
            ModScreen.Builder b = ModScreen.builder(name + " config");
            b.line("config/" + config.file().getFileName());
            config.entries().forEach((key, value) -> {
                String served = config.serverValue(key);
                String later = config.restartServerValue(key);
                if (served != null) { // the server's value is in use: shown, not editable, never saved
                    b.line(YELLOW + "[set by server] " + RESET + key + " = " + served + GRAY + "  (yours: " + value + ")");
                } else if (later != null) {
                    b.line(GOLD + "[needs restart] " + RESET + key + GRAY + ": the server uses " + later);
                    b.field(key, key + " (needs restart)", value);
                } else if (config.needsRestart(key)) {
                    b.field(key, key + " (needs restart)", value);
                } else if (config.isShared(key)) {
                    b.field(key, key + " (shared: the server decides while joined)", value);
                } else {
                    b.field(key, key, value);
                }
            });
            b.footerFormButton("Save", (client, values) -> save(mod, id, config, log, values));
            b.footerButton("Back", Client::closeScreen);
            return b.build();
        };
    }

    private static void save(ArborMod mod, String id, PropertiesConfig config, ModLogger log, Map<String, String> values) {
        try {
            config.save(id, values);
        } catch (IOException e) {
            log.warn("could not save " + config.file() + ": " + e);
            return;
        }
        ModLoader.log("config screen: saved " + config.file().getFileName() + " (" + values.size() + " properties)");
        try {
            mod.onConfigChanged(config);
        } catch (Throwable t) {
            ModFailures.report(id, "onConfigChanged", t);
        }
    }
}
