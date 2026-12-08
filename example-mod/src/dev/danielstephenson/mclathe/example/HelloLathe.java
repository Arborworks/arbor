package dev.danielstephenson.mclathe.example;

import dev.danielstephenson.mclathe.api.ArgType;
import dev.danielstephenson.mclathe.api.Commands;
import dev.danielstephenson.mclathe.api.DataStore;
import dev.danielstephenson.mclathe.api.Events;
import dev.danielstephenson.mclathe.api.LatheMod;
import dev.danielstephenson.mclathe.api.ModConfig;
import dev.danielstephenson.mclathe.api.ModContext;
import dev.danielstephenson.mclathe.api.ModLogger;
import dev.danielstephenson.mclathe.api.Scheduler;

/**
 * The example server mod: logs every server event, has a config file (config/hello-lathe.properties),
 * {@code /hello [name]}, an operator-only {@code /poke <player> [times]}, keeps blocks at or below a
 * configured height from being broken and drops chat messages containing a configured word.
 * It also shows the scheduler, messages (chat, action bar, title), permission levels, persistent
 * server data (a start counter), player leave and a cancellable block place.
 */
public final class HelloLathe implements LatheMod {

    @Override
    public String id() {
        return "hello-lathe";
    }

    @Override
    public void onLoad(ModContext context) {
        ModLogger log = context.logger();
        ModConfig config = context.config();
        String greeting = config.get("greeting", "welcome");
        int reportSeconds = Math.max(1, config.getInt("report-every-seconds", 30));
        boolean logBlocks = config.getBoolean("log-blocks", true);
        long ticksPerReport = 20L * reportSeconds;
        int protectY = config.getInt("protect-at-or-below-y", -64);
        String blockedWord = config.get("blocked-word", "forbidden");
        int denyPlaceY = config.getInt("deny-place-at-or-above-y", 320);
        log.info("loaded (greeting=\"" + greeting + "\", report every " + reportSeconds + " s, side " + context.side()
                + ", game " + context.gameVersion() + ")");

        Events events = context.events();
        events.onServerStarted(server -> {
            log.info("server started; hello from mc-lathe");
            // Persistent data: survives restarts, kept in mc-lathe-data/hello-lathe/server.properties
            DataStore data = context.serverData();
            int starts = Integer.parseInt(data.get("starts", "0")) + 1;
            data.set("starts", Integer.toString(starts));
            log.info("server start #" + starts + " (from mod data)");
            // Scheduler: a repeating task that cancels itself after three runs
            int[] runs = {0};
            Scheduler.Task[] task = {null};
            task[0] = context.scheduler().runEvery(20, () -> {
                if (++runs[0] == 3) {
                    task[0].cancel();
                    log.info("repeating task ran 3 times, cancelled");
                }
            });
        });
        events.onTick(server -> {
            if (server.tickCount() % ticksPerReport == 0) {
                log.info("tick " + server.tickCount());
            }
        });
        events.onPlayerJoin(player -> {
            log.info(greeting + ", " + player.name() + " (permission level " + player.permissionLevel()
                    + ", at " + player.location() + ")");
            // Two seconds later: a chat line, the action bar and a title, to this player only
            context.scheduler().runLater(40, () -> {
                player.sendMessage(greeting + ", " + player.name() + "! This server runs mc-lathe.");
                player.sendActionBar("mc-lathe action bar for " + player.name());
                player.sendTitle("mc-lathe", "hello " + player.name());
                log.info("40 ticks after join: sent message, action bar and title to " + player.name()
                        + " (online: " + context.server().players().size() + ")");
            });
        });
        events.onPlayerLeave(player -> log.info(player.name() + " left"));
        events.onBeforeBlockPlace(e -> {
            if (e.pos().y() >= denyPlaceY) {
                e.cancel();
                log.info("kept " + e.player().name() + " from placing a block at " + e.pos() + " (y >= " + denyPlaceY + ")");
            } else {
                log.info(e.player().name() + " places a block at " + e.pos());
            }
        });
        events.onServerStopping(server -> log.info("server stopping after " + server.tickCount() + " ticks"));
        if (logBlocks) {
            events.onBlockUse(e -> log.info(e.player().name() + " used block at " + e.pos()));
            events.onBlockBreak(e -> log.info(e.player().name() + " broke block at " + e.pos()));
        }
        events.onChat(msg -> log.info("chat from " + msg.player().name() + ": " + msg.text()));
        events.onBeforeBlockBreak(e -> {
            if (e.pos().y() <= protectY) {
                e.cancel();
                log.info("kept block at " + e.pos() + " (protected, y <= " + protectY + "), " + e.player().name() + " may not break it");
            }
        });
        events.onBeforeChat(msg -> {
            if (!blockedWord.isEmpty() && msg.text().toLowerCase(java.util.Locale.ROOT).contains(blockedWord)) {
                msg.cancel();
                log.info("dropped chat from " + msg.player().name() + " (contains \"" + blockedWord + "\")");
            }
        });

        Commands commands = context.commands();
        // /hello and /hello <name>
        commands.command("hello").optionalArgument("name", ArgType.WORD).executes(sender -> {
            String who = sender.args().has("name") ? sender.args().string("name") : sender.name();
            log.info("/hello run by " + sender.name() + (sender.args().has("name") ? " for " + who : ""));
            sender.reply(greeting + ", " + who + " (mods: " + String.join(", ", context.loadedMods()) + ")");
        });
        // /poke <target> [times]: game masters (operator level 2) and the console only
        commands.command("poke").permission(2).argument("target", ArgType.PLAYER)
                .optionalArgument("times", ArgType.INTEGER).executes(sender -> {
                    int times = sender.args().has("times") ? sender.args().integer("times") : 1;
                    String target = sender.args().player("target").name();
                    log.info("/poke run by " + sender.name() + ": poked " + target + " " + times + " time(s)"
                            + " (sender is " + (sender.player().isPresent() ? "a player" : "not a player")
                            + ", level 4: " + sender.hasPermission(4) + ")");
                    sender.reply("poked " + target + " " + times + " time(s)");
                });
    }
}
