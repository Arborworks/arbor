package dev.danielstephenson.arbor.testmods.brokenload;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

/** Throws in onLoad: must be skipped with one log line, the others load. */
public final class BrokenLoadMod implements ArborMod {
    @Override public String id() { return "broken-load"; }

    @Override public void onLoad(ModContext context) {
        throw new IllegalStateException("deliberate failure in onLoad");
    }
}
