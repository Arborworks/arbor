package dev.danielstephenson.arbor.testmods.needsnewer;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

/** Needs an Arbor far newer than this one: must not load. */
public final class NeedsNewerMod implements ArborMod {
    @Override public String id() { return "needs-newer"; }

    @Override public void onLoad(ModContext context) {
        context.logger().info("THIS MUST NOT RUN");
    }
}
