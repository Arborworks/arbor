package dev.danielstephenson.arbor.example.client;

import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;

/**
 * The example client mod: logs when the client has loaded, at the title screen, every N ticks and on
 * stop, and shows a line of text in the top-left corner of the in-game HUD.
 */
public final class HelloArborClient implements ArborMod {

    @Override
    public String id() {
        return "hello-arbor-client";
    }

    @Override
    public void onLoad(ModContext context) {
        ModLogger log = context.logger();
        long every = Math.max(1, context.config().getInt("report-every-ticks", 200));
        log.info("loaded (side " + context.side() + ")");
        ClientEvents events = context.clientEvents();
        events.onClientStarted(client -> log.info("client started; hello from arbor"));
        events.onTitleScreen(client -> log.info("title screen shown"));
        events.onClientTick(client -> {
            if (client.tickCount() % every == 0) {
                log.info("client tick " + client.tickCount());
            }
        });
        events.onClientStopping(client -> log.info("client stopping after " + client.tickCount() + " ticks"));
        // Network: once the server says hello, ping it; show its pong on the HUD
        String[] lastPong = {null};
        context.network().onServerReady(serverMods -> {
            log.info("server runs Arbor (mods: " + String.join(", ", serverMods) + "); sending ping");
            log.info("ping sent: " + context.network().sendToServer("hello/ping", "ping from the client mod"));
        });
        context.network().onMessageFromServer("hello/pong", msg -> {
            lastPong[0] = msg.text();
            log.info("got " + msg.text());
        });
        String hudText = context.config().get("hud-text", "arbor: %d mod(s) loaded");
        boolean[] loggedHud = {false};
        events.onHudText(hud -> {
            hud.text(String.format(hudText, context.loadedMods().size()), 4, 4, 0xFFFFFF);
            if (lastPong[0] != null) {
                hud.text("server says: " + lastPong[0], 4, 16, 0x80FF80);
            }
            if (!loggedHud[0]) {
                loggedHud[0] = true;
                log.info("HUD text drawn (" + hud.width() + "x" + hud.height() + " GUI pixels)");
            }
        });
    }
}
