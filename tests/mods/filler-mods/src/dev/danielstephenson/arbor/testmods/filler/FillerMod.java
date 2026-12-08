package dev.danielstephenson.arbor.testmods.filler;

import dev.danielstephenson.arbor.api.ArborMod;

/** Base of the filler mods (ten in one jar, without a descriptor: each id is its own). */
abstract class FillerMod implements ArborMod {
    @Override public String version() { return "1.0"; }
}
