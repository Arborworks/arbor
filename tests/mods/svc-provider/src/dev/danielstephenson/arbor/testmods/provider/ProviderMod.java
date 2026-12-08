package dev.danielstephenson.arbor.testmods.provider;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

/** Provides {@link Greeter} to the mods that depend on it. */
public final class ProviderMod implements ArborMod {
    @Override public String id() { return "svc-provider"; }

    @Override public void onLoad(ModContext context) {
        context.services().provide(Greeter.class, who -> "Hello, " + who + " (from svc-provider)");
    }
}
