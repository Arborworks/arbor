package dev.danielstephenson.arbor.example.client;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ClientEvents;
import dev.danielstephenson.arbor.api.HudCanvas.Anchor;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.ModScreen;
import dev.danielstephenson.arbor.api.ScreenBuildContext;
import dev.danielstephenson.arbor.api.ScreenKind;
import dev.danielstephenson.arbor.api.ListItem;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.Tab;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.List;

/**
 * The example client mod: logs when the client has loaded, at the title screen, every N ticks and on
 * stop; shows a line of text in the top-left corner of the in-game HUD; registers two keys (they appear
 * in Controls under "Hello Arbor"): one writes to the chat and the action bar, one opens a small screen
 * with text and buttons; a third key opens a declarative UI-tree screen (a row, a grid, a text field, buttons); a fourth opens a
 * second one with tabs, a list, item icons, a slider, a toggle and a cycle button.
 */
public final class HelloArborClient implements ArborMod {

    @Override
    public String id() {
        return "hello-arbor-client";
    }

    @Override
    public String name() {
        return "Hello Arbor (client)";
    }

    @Override
    public String version() {
        return "0.1";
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

        hudAnchors(context);
        screenButtons(context);
        minimap(context);
        events.onJoinWorld(client -> log.info("joined a world or server"));
        events.onLeaveWorld(client -> log.info("left the world or server"));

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
        events.registerKey("ui-demo", "Open the UI tree demo", context.config().get("ui-key", "U"), "Hello Arbor",
                client -> {
                    log.info("key ui-demo pressed");
                    client.openScreen(uiDemo(log));
                });
        events.registerKey("ui-widgets", "Open the UI widgets demo", context.config().get("ui-widgets-key", "I"),
                "Hello Arbor", client -> {
                    log.info("key ui-widgets pressed");
                    client.openScreen(uiWidgets(log));
                });
        events.registerKey("ui-images", "Open the UI images demo", context.config().get("ui-images-key", "Z"),
                "Hello Arbor", client -> {
                    log.info("key ui-images pressed");
                    client.openScreen(uiImages(context, log));
                });
        events.registerKey("canvas-demo", "Open the canvas demo", context.config().get("canvas-key", "V"),
                "Hello Arbor", client -> {
                    log.info("key canvas-demo pressed");
                    client.openScreen(canvasDemo(log));
                });
    }

    /**
     * The third UI demo (U1c): a PNG from this mod's own jar, one that is not in the jar (shown as a placeholder), a
     * tooltip, and a button that stays disabled until a toggle is ticked.
     */
    private static UiScreen uiImages(ModContext context, ModLogger log) {
        return UiScreen.builder("UI images demo")
                .root(Ui.column(
                        Ui.row(Ui.image(context, "ui-demo-swatch.png", 64, 64)
                                        .tooltip("A 32x32 PNG from this mod's own jar,\ndrawn at 64x64 GUI pixels."),
                                Ui.image(context, "no-such-image.png", 32, 32)),
                        Ui.spacer(0, 4),
                        Ui.toggle("armed", "Arm the button", false),
                        Ui.button("fire", "Fire").width(120).enabledIf("armed").tooltip("Enabled once the box above is ticked."),
                        Ui.button("close", "Close").width(120)))
                .onChange("armed", (client, state) -> log.info("ui-demo: armed=" + state.flag("armed")))
                .onClick("fire", (client, state) -> log.info("ui-demo: click fire"))
                .onClick("close", (client, state) -> {
                    log.info("ui-demo: click close");
                    client.closeScreen();
                })
                .build();
    }

    /**
     * A button on the vanilla title, pause and options screens (bottom-right corner; Arbor keeps it clear of the
     * vanilla widgets); it opens the UI tree demo. {@code screen-buttons=false} in the config turns them off.
     */
    private static void screenButtons(ModContext context) {
        if (!Boolean.parseBoolean(context.config().get("screen-buttons", "true"))) {
            return;
        }
        ModLogger log = context.logger();
        for (ScreenKind kind : ScreenKind.values()) {
            context.clientEvents().onScreenBuilt(kind, screen -> screen.addButton("UI demo", ScreenBuildContext.Corner.BOTTOM_RIGHT, 70, client -> {
                log.info("screen button clicked on " + kind);
                client.openScreen(uiDemo(log));
            }));
        }
    }

    /**
     * A screen with a custom drawing canvas: a gradient, outlines, scaled text, a vanilla texture and an item. The
     * painter runs every frame; it logs {@code canvas-demo: drawn} once (the proof script waits on that line). Two
     * magenta bands deliberately overflow the canvas: the loader's clipping must keep them inside (the proof script
     * counts magenta pixels outside the rectangle). The Pose button opens {@link #canvasPoseDemo}.
     */
    private static UiScreen canvasDemo(ModLogger log) {
        boolean[] logged = {false};
        return UiScreen.builder("Canvas demo")
                .root(Ui.column(
                        Ui.canvas(240, 110, canvas -> {
                            canvas.fillGradient(0, 0, 240, 110, 0xFF2040A0, 0xFF102010);
                            canvas.outline(0, 0, 240, 110, 0xFFFFFFFF);
                            canvas.outline(4, 4, 232, 102, 0xFFFFD040);
                            canvas.fill(10, 10, 40, 40, 0xFFB03030);
                            canvas.text("Arbor canvas", 56, 12, 0xFFFFFFFF, true, 2.0f);
                            canvas.text("scaled text, shadow", 56, 34, 0xFFE0E0E0, true, 1.0f);
                            canvas.texture("minecraft:textures/block/stone.png", 12, 56, 32, 32, 0, 0, 16, 16, 16, 16);
                            canvas.item("minecraft:diamond", 60, 62);
                            canvas.item("minecraft:golden_apple", 84, 62);
                            canvas.textWrapped("Wrapped text flows within a width.", 112, 60, 118, 0xFFFFFFFF, false);
                            // deliberate overflow, clipped by the loader: a band across the sides, a bar past top and bottom
                            canvas.fill(-30, 92, 300, 6, 0xFFFF00FF);
                            canvas.fill(226, -20, 6, 150, 0xFFFF00FF);
                            if (!logged[0]) {
                                logged[0] = true;
                                log.info("canvas-demo: drawn " + canvas.width() + "x" + canvas.height());
                            }
                        }),
                        Ui.spacer(0, 4),
                        Ui.row(Ui.button("pose", "Pose").width(90), Ui.spacer(8, 0), Ui.button("close", "Close").width(90))))
                .onClick("pose", (client, state) -> {
                    log.info("canvas-demo: click pose");
                    client.openScreen(canvasPoseDemo(log));
                })
                .onClick("close", (client, state) -> {
                    log.info("canvas-demo: click close");
                    client.closeScreen();
                })
                .build();
    }

    /**
     * The pose and clip demo: nested clips (an oversized magenta fill shows only inside both), a rotated square, items
     * drawn at scale 3 and 2, and the player's model. Logs {@code canvas-pose: drawn} once.
     */
    private static UiScreen canvasPoseDemo(ModLogger log) {
        boolean[] logged = {false};
        return UiScreen.builder("Canvas pose demo")
                .root(Ui.column(
                        Ui.canvas(240, 130, canvas -> {
                            canvas.fillGradient(0, 0, 240, 130, 0xFF303030, 0xFF101010);
                            canvas.outline(0, 0, 240, 130, 0xFFFFFFFF);
                            // nested clips: the fill is visible only where both rectangles overlap (40,20 .. 112,64)
                            canvas.pushClip(8, 8, 104, 56);
                            canvas.pushClip(40, 20, 90, 60);
                            canvas.fill(-50, -50, 400, 300, 0xFFFF00FF);
                            canvas.popClip();
                            canvas.popClip();
                            canvas.outline(8, 8, 104, 56, 0xFFFFD040);
                            canvas.outline(40, 20, 72, 44, 0xFF40FFD0);
                            // a rotated, translated square with a label
                            canvas.push();
                            canvas.translate(172, 36);
                            canvas.rotate(25f);
                            canvas.fill(-20, -12, 40, 24, 0xFFC03030);
                            canvas.outline(-20, -12, 40, 24, 0xFFFFFFFF);
                            canvas.text("rot", -8, -4, 0xFFFFFFFF, true, 1f);
                            canvas.pop();
                            // items at scale
                            canvas.item("minecraft:diamond", 8, 78, 3f);
                            canvas.item("minecraft:golden_apple", 64, 78, 2f);
                            // the player's model, as the inventory screen draws it
                            canvas.player(120, 66, 60, 62, 27, 20f, 10f);
                            canvas.text("pose", 190, 100, 0xFFFFFF55, true, 2f);
                            if (!logged[0]) {
                                logged[0] = true;
                                log.info("canvas-pose: drawn " + canvas.width() + "x" + canvas.height());
                            }
                        }),
                        Ui.spacer(0, 4),
                        Ui.button("close", "Close").width(90)))
                .onClick("close", (client, state) -> {
                    log.info("canvas-pose: click close");
                    client.closeScreen();
                })
                .build();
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

    /**
     * A screen from the declarative UI tree: a row (label + text field), a 3-column grid of buttons, and a row of
     * buttons; every event is logged as {@code ui-demo: ...} (the proof script reads these lines).
     */
    private static UiScreen uiDemo(ModLogger log) {
        return UiScreen.builder("UI tree demo")
                .root(Ui.column(
                        Ui.row(Ui.label("Name:"), Ui.textField("name", "type here", "").width(120)),
                        Ui.spacer(0, 4),
                        Ui.grid(3,
                                Ui.button("a1", "A1").width(60), Ui.button("a2", "A2").width(60), Ui.button("a3", "A3").width(60),
                                Ui.button("b1", "B1").width(60), Ui.button("b2", "B2").width(60), Ui.button("b3", "B3").width(60)),
                        Ui.spacer(0, 4),
                        Ui.row(Ui.button("hello", "Say hello").width(90), Ui.button("close", "Close").width(90))))
                .onChange("name", (client, state) -> log.info("ui-demo: change name=" + state.text("name")))
                .onClick("a1", (client, state) -> log.info("ui-demo: click a1"))
                .onClick("a2", (client, state) -> log.info("ui-demo: click a2"))
                .onClick("a3", (client, state) -> log.info("ui-demo: click a3"))
                .onClick("b1", (client, state) -> log.info("ui-demo: click b1"))
                .onClick("b2", (client, state) -> log.info("ui-demo: click b2"))
                .onClick("b3", (client, state) -> log.info("ui-demo: click b3"))
                .onClick("hello", (client, state) -> {
                    log.info("ui-demo: click hello name=" + state.text("name"));
                    client.showMessage("hello " + state.text("name") + " (from the UI tree demo)");
                })
                .onClick("close", (client, state) -> {
                    log.info("ui-demo: click close");
                    client.closeScreen();
                })
                .build();
    }

    /**
     * The second UI demo: tabs (a shop with item icons and a list, a settings tab with a slider, a toggle and a
     * cycle button); every event is logged as {@code ui-demo: ...}.
     */
    private static UiScreen uiWidgets(ModLogger log) {
        Node shop = Ui.column(
                Ui.row(Ui.itemIcon("minecraft:diamond", 1), Ui.itemIcon("minecraft:golden_apple", 3),
                        Ui.itemIcon("minecraft:arbor_nonexistent", 1)),
                Ui.list("rows", List.of(new ListItem("row1", "Wheat"), new ListItem("row2", "Iron ingot"),
                        new ListItem("row3", "Emerald")), -1).width(150));
        Node settings = Ui.column(
                Ui.slider("qty", "Quantity", 0, 10, 1, 3).width(150),
                Ui.toggle("flag", "Notify me", false),
                Ui.cycle("mode", "Mode", List.of("Easy", "Normal", "Hard"), 1).width(150));
        return UiScreen.builder("UI widgets demo")
                .root(Ui.column(Ui.tabs("tabs", new Tab("shop", "Shop", shop), new Tab("settings", "Settings", settings)),
                        Ui.spacer(0, 4), Ui.button("close", "Close").width(90)))
                .onChange("tabs", (client, state) -> log.info("ui-demo: tab " + state.text("tabs")))
                .onChange("rows", (client, state) -> log.info("ui-demo: select " + state.text("rows")))
                .onChange("qty", (client, state) -> log.info("ui-demo: slider qty=" + state.text("qty")))
                .onChange("flag", (client, state) -> log.info("ui-demo: toggle flag=" + state.flag("flag")))
                .onChange("mode", (client, state) -> log.info("ui-demo: cycle mode=" + state.text("mode")))
                .onClick("close", (client, state) -> {
                    log.info("ui-demo: click close");
                    client.closeScreen();
                })
                .build();
    }

    /**
     * A tiny corner map: 32x32 surface colours around the player ({@code Client.world()}), drawn with
     * {@code HudCanvas.image}. The server's {@code minimap} policy is obeyed: {@code off} shows a note instead.
     * Key N asks the example server mod to flip the policy.
     */
    private static void minimap(ModContext context) {
        ModLogger log = context.logger();
        int size = 32;
        int[] pixels = new int[size * size];
        int[] frame = {0};
        String[] lastPolicy = {null};
        boolean[] loggedDrawn = {false};
        boolean[] loggedOff = {false};
        Client[] current = {null};
        context.clientEvents().onClientTick(c -> current[0] = c);
        context.clientEvents().onHudText(hud -> {
            Client client = current[0];
            if (client == null) {
                return;
            }
            String policy = client.serverPolicy("minimap").orElse("surface");
            if (!policy.equals(lastPolicy[0])) {
                lastPolicy[0] = policy;
                log.info("minimap: server policy is " + policy);
            }
            if (policy.equals("off")) {
                hud.text("minimap disabled by server", 4, 60, 0xFFAA55);
                if (!loggedOff[0]) {
                    loggedOff[0] = true;
                    log.info("minimap: disabled by server, note shown");
                }
                return;
            }
            var world = client.world();
            if (world.isEmpty()) {
                return;
            }
            if (frame[0]++ % 10 == 0) {
                int px = (int) Math.floor(world.get().x());
                int pz = (int) Math.floor(world.get().z());
                int loaded = 0;
                for (int dz = 0; dz < size; dz++) {
                    for (int dx = 0; dx < size; dx++) {
                        int c = world.get().topColor(px - size / 2 + dx, pz - size / 2 + dz);
                        pixels[dz * size + dx] = c != 0 ? c : 0xFF202020;
                        loaded += c != 0 ? 1 : 0;
                    }
                }
                pixels[(size / 2) * size + size / 2] = 0xFFFF0000; // the player
                if (!loggedDrawn[0] && loaded > 0) {
                    loggedDrawn[0] = true;
                    log.info("minimap: drawn " + size + "x" + size + " around the player, " + loaded + " columns loaded, dimension "
                            + world.get().dimension());
                }
            }
            hud.image(pixels, size, size, 4, 60, 3);
        });
        context.clientEvents().registerKey("minimap-toggle", "Ask the server to flip the minimap policy",
                context.config().get("minimap-key", "N"), "Hello Arbor", c -> {
                    boolean sent = context.network().serverHasArbor() && context.network().sendToServer("hello/minimap", "flip");
                    log.info("key minimap-toggle pressed; request sent: " + sent);
                });
    }

    /**
     * HUD anchors with background panels in the other three corners and near the middle (the top-left
     * line is drawn by the listener above); {@code hud-anchors=false} in the config turns them off.
     */
    private static void hudAnchors(ModContext context) {
        boolean[] on = {Boolean.parseBoolean(context.config().get("hud-anchors", "true"))};
        boolean[] logged = {false};
        context.clientEvents().onHudText(hud -> {
            if (!on[0]) {
                return;
            }
            hud.anchoredLabel("TOP RIGHT", Anchor.TOP_RIGHT, 4, 24, 0xFFFF55, true, 1f, 0xA0000000, 2);
            hud.anchoredLabel("BOTTOM LEFT", Anchor.BOTTOM_LEFT, 4, 46, 0x55FFFF, false, 1f, 0xA0000000, 2);
            hud.anchoredLabel("BOTTOM RIGHT", Anchor.BOTTOM_RIGHT, 4, 4, 0xFF8080, true, 1f, 0xA0000000, 2);
            hud.anchoredLabel("CENTER x2", Anchor.CENTER, 0, 40, 0xFFFFFF, true, 2f, 0xA0204080, 3);
            if (!logged[0]) {
                logged[0] = true;
                context.logger().info("HUD anchors drawn (" + hud.width() + "x" + hud.height() + ")");
            }
        });
        context.clientEvents().registerConfigScreen(() -> ModScreen.builder("Hello Arbor settings")
                .line("HUD anchors are " + (on[0] ? "on" : "off"))
                .button("Toggle HUD anchors", client -> {
                    on[0] = !on[0];
                    context.logger().info("config screen: HUD anchors " + (on[0] ? "on" : "off"));
                    client.closeScreen();
                })
                .button("Close", client -> {
                    context.logger().info("config screen closed");
                    client.closeScreen();
                })
                .build());
        context.logger().info("config screen registered for the Mods screen");
    }
}
