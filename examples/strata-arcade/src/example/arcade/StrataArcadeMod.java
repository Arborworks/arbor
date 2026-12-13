package example.arcade;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.LiveImage;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiCanvas;
import dev.danielstephenson.arbor.api.UiScreen;
import java.nio.file.Path;

/**
 * Strata Arcade: press K (key id {@code strata-arcade}) to play a marble game that libstrata renders (3D, lit, off
 * screen) on its own thread and a canvas shows live. Arrow keys or WASD roll the marble. libstrata is found through
 * -Dstrata.lib=PATH or the STRATA_LIB environment variable; without it the screen says so.
 */
public final class StrataArcadeMod implements ArborMod {
    private ArcadeLoop loop;
    private LiveImage image;

    @Override public String id() { return "strata-arcade"; }

    @Override public void onLoad(ModContext context) {
        if (context.side() != Side.CLIENT) {
            return;
        }
        ModLogger log = context.logger();
        context.clientEvents().registerKey("strata-arcade", "Open Strata Arcade", context.config().get("key", "K"), "Strata Arcade",
                client -> {
                    log.info("key strata-arcade pressed");
                    client.openScreen(open(client, log));
                });
        log.info("strata-arcade: loaded; press K");
    }

    private synchronized UiScreen open(Client client, ModLogger log) {
        Path lib = ArcadeLoop.configuredLibrary();
        if (loop == null && lib != null) {
            image = client.liveImage("strata-arcade", ArcadeLoop.SIZE, ArcadeLoop.SIZE);
            loop = new ArcadeLoop(lib, image, log::info);
            Thread t = new Thread(loop, "strata-arcade");
            t.setDaemon(true);
            t.start();
        }
        ArcadeLoop l = loop;
        LiveImage img = image;
        return UiScreen.builder("Strata Arcade")
                .root(Ui.column(
                        Ui.canvas(ArcadeLoop.SIZE, ArcadeLoop.SIZE + 14, c -> paint(c, client, l, img, lib)),
                        Ui.spacer(0, 3),
                        Ui.button("close", "Close").width(90)))
                .onClick("close", (cl, state) -> cl.closeScreen())
                .build();
    }

    private static void paint(UiCanvas c, Client client, ArcadeLoop loop, LiveImage img, Path lib) {
        c.fill(0, 0, c.width(), c.height(), 0xFF101018);
        if (lib == null || loop == null) {
            c.textWrapped("libstrata not found. Start the game with -Dstrata.lib=/path/to/libstrata.so (or set STRATA_LIB).",
                    6, 6, c.width() - 12, 0xFFFFAA55, true);
            return;
        }
        loop.touch();
        loop.setInput(keys(client));
        if (!loop.status().isEmpty() || loop.frames() == 0) {
            c.textWrapped(loop.status().isEmpty() ? "waiting for the first frame..." : loop.status(), 6, 6, c.width() - 12, 0xFFFFFFFF, true);
            return;
        }
        c.liveImage(img, 0, 0, ArcadeLoop.SIZE, ArcadeLoop.SIZE);
        c.text("Score " + loop.score() + "   arrows / WASD", 4, ArcadeLoop.SIZE + 3, 0xFFFFFFFF);
    }

    private static int keys(Client client) {
        int m = 0;
        if (client.isKeyDown(263) || client.isKeyDown(65)) m |= ArcadeGame.LEFT;
        if (client.isKeyDown(262) || client.isKeyDown(68)) m |= ArcadeGame.RIGHT;
        if (client.isKeyDown(265) || client.isKeyDown(87)) m |= ArcadeGame.UP;
        if (client.isKeyDown(264) || client.isKeyDown(83)) m |= ArcadeGame.DOWN;
        return m;
    }
}
