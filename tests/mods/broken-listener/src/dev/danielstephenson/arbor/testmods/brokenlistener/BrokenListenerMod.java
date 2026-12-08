package dev.danielstephenson.arbor.testmods.brokenlistener;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

/** Loads fine, then throws in a tick listener, a command and a scheduled task: the game and the others carry on. */
public final class BrokenListenerMod implements ArborMod {
    @Override public String id() { return "broken-listener"; }

    @Override public void onLoad(ModContext context) {
        context.events().onTick(server -> {
            throw new IllegalStateException("deliberate failure in a tick listener");
        });
        context.commands().register("breakme", sender -> {
            throw new IllegalStateException("deliberate failure in a command");
        });
        context.scheduler().runEvery(20, () -> {
            throw new IllegalStateException("deliberate failure in a scheduled task");
        });
    }
}
