package dev.danielstephenson.arbor.testmods.missingdep;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

/** Depends on a mod that is not installed: must not load. */
public final class MissingDepMod implements ArborMod {
    @Override public String id() { return "missing-dep"; }

    @Override public void onLoad(ModContext context) {
        context.logger().info("THIS MUST NOT RUN");
    }
}
