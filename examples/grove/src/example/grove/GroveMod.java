package example.grove;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.Side;

/** Grove: a client-only demo mod. Press G (key id {@code grove}) to open a procedurally growing tree. */
public final class GroveMod implements ArborMod {
    @Override
    public String id() {
        return "grove";
    }

    @Override
    public void onLoad(ModContext context) {
        if (context.side() != Side.CLIENT) {
            return;
        }
        var log = context.logger();
        context.clientEvents().registerKey("grove", "Open the Grove", context.config().get("key", "G"), "Grove",
                client -> {
                    log.info("key grove pressed");
                    client.openScreen(GroveScreen.open(log));
                });
        log.info("grove: loaded; press G to grow a tree");
    }
}
