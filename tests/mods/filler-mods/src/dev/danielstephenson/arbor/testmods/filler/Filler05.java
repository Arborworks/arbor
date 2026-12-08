package dev.danielstephenson.arbor.testmods.filler;

import dev.danielstephenson.arbor.api.ModContext;

/** A mod that does nothing: it only makes the Mods screen's list long. */
public final class Filler05 extends FillerMod {
    @Override public String id() { return "filler-05"; }

    @Override public void onLoad(ModContext context) {}
}
