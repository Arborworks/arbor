package dev.danielstephenson.mclathe.example.client;

import dev.danielstephenson.mclathe.api.ClientEvents;
import dev.danielstephenson.mclathe.api.LatheMod;
import dev.danielstephenson.mclathe.api.ModContext;
import dev.danielstephenson.mclathe.api.ModLogger;

/**
 * The example client mod: logs when the client has loaded, at the title screen, every N ticks and on
 * stop, and shows a line of text in the top-left corner of the in-game HUD.
 */
public final class HelloLatheClient implements LatheMod {

    @Override
    public String id() {
        return "hello-lathe-client";
    }

    @Override
    public void onLoad(ModContext context) {
        ModLogger log = context.logger();
        long every = Math.max(1, context.config().getInt("report-every-ticks", 200));
        log.info("loaded (side " + context.side() + ")");
        ClientEvents events = context.clientEvents();
        events.onClientStarted(client -> log.info("client started; hello from mc-lathe"));
        events.onTitleScreen(client -> log.info("title screen shown"));
        events.onClientTick(client -> {
            if (client.tickCount() % every == 0) {
                log.info("client tick " + client.tickCount());
            }
        });
        events.onClientStopping(client -> log.info("client stopping after " + client.tickCount() + " ticks"));
        String hudText = context.config().get("hud-text", "mc-lathe: %d mod(s) loaded");
        boolean[] loggedHud = {false};
        events.onHudText(hud -> {
            hud.text(String.format(hudText, context.loadedMods().size()), 4, 4, 0xFFFFFF);
            if (!loggedHud[0]) {
                loggedHud[0] = true;
                log.info("HUD text drawn (" + hud.width() + "x" + hud.height() + " GUI pixels)");
            }
        });
    }
}
