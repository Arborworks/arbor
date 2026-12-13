package dev.danielstephenson.arbor.testmods.configdemo;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ConfigScope;
import dev.danielstephenson.arbor.api.ModConfig;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;

/** A mod with a config file and no config screen: the Mods screen lists its properties and saves them. */
public final class ConfigDemoMod implements ArborMod {
    private ModLogger log;

    @Override public String id() { return "config-demo"; }

    @Override public void onLoad(ModContext context) {
        log = context.logger();
        // volume: the server's value applies while joined; greeting: shared but read at start only; loud stays personal
        context.config().declare("volume", ConfigScope.SHARED);
        context.config().declare("greeting", ConfigScope.SHARED, true);
        report(context.config(), "loaded");
    }

    @Override public void onConfigChanged(ModConfig config) {
        report(config, "changed");
    }

    private void report(ModConfig config, String what) {
        log.info("config " + what + ": greeting=" + config.get("greeting", "hello") + " volume=" + config.getInt("volume", 5)
                + " loud=" + config.getBoolean("loud", false));
    }
}
