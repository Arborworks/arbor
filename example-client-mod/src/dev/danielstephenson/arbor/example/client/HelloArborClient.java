package dev.danielstephenson.arbor.example.client;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.ModScreen;

/**
 * The example client mod: logs when the client has loaded, at the title screen, every N ticks and on
 * stop; shows a line of text in the top-left corner of the in-game HUD; registers two keys (they appear
 * in Controls under "Hello Arbor"): one writes to the chat and the action bar, one opens a small screen
 * with text and buttons.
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
        // Showcase: key G asks the server for a virtual ruby; the server's answers land here.
        String[] lastRuby = {null};
        context.network().onMessageFromServer("hello/ruby", msg -> {
            lastRuby[0] = msg.text();
            log.info("got ruby reply: " + msg.text());
        });
        String hudText = context.config().get("hud-text", "arbor: %d mod(s) loaded");
        boolean[] loggedHud = {false};
        events.onHudText(hud -> {
            hud.text(String.format(hudText, context.loadedMods().size()), 4, 4, 0xFFFFFF);
            if (lastPong[0] != null) {
                hud.text("server says: " + lastPong[0], 4, 16, 0x80FF80);
            }
            if (lastRuby[0] != null) {
                hud.text("ruby: " + lastRuby[0], 4, 28, 0xFF6060);
            }
            if (!loggedHud[0]) {
                loggedHud[0] = true;
                log.info("HUD text drawn (" + hud.width() + "x" + hud.height() + " GUI pixels)");
            }
        });

        // Keys: real game key mappings, rebindable in Controls, saved with the game's options.
        events.registerKey("say-hello", "Say hello", context.config().get("say-key", "J"), "Hello Arbor", client -> {
            log.info("key say-hello pressed");
            client.showMessage("hello from the arbor example mod");
            client.showActionBar("hello (action bar)");
        });
        events.registerKey("ask-ruby", "Ask the server for a ruby", context.config().get("ruby-key", "G"), "Hello Arbor",
                client -> {
                    boolean sent = context.network().serverHasArbor()
                            && context.network().sendToServer("hello/ruby-request", "a ruby, please");
                    log.info("key ask-ruby pressed; request sent: " + sent);
                    client.showActionBar(sent ? "asking the server for a ruby..." : "this server does not run Arbor");
                });
        events.registerKey("open-menu", "Open the example screen", context.config().get("menu-key", "K"),
                "Hello Arbor", client -> {
                    log.info("key open-menu pressed");
                    client.openScreen(menu(log));
                });
    }

    /** A mod screen: a title, two lines of text and two buttons. */
    private static ModScreen menu(ModLogger log) {
        return ModScreen.builder("Hello Arbor")
                .line("This screen comes from a mod.")
                .line("No game classes were subclassed by the mod.")
                .button("Say hello", client -> {
                    log.info("screen button 'Say hello' clicked");
                    client.showMessage("hello from the example screen");
                })
                .button("Close", Client::closeScreen)
                .build();
    }
}
