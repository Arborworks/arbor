package dev.danielstephenson.mclathe.example;

import dev.danielstephenson.mclathe.api.ArgType;
import dev.danielstephenson.mclathe.api.Commands;
import dev.danielstephenson.mclathe.api.Events;
import dev.danielstephenson.mclathe.api.LatheMod;
import dev.danielstephenson.mclathe.api.ModConfig;
import dev.danielstephenson.mclathe.api.ModContext;
import dev.danielstephenson.mclathe.api.ModLogger;

/**
 * The example server mod: logs every server event, has a config file (config/hello-lathe.properties),
 * {@code /hello [name]}, an operator-only {@code /poke <player> [times]}, keeps blocks at or below a
 * configured height from being broken and drops chat messages containing a configured word.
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
        log.info("loaded (greeting=\"" + greeting + "\", report every " + reportSeconds + " s, side " + context.side() + ")");

        Events events = context.events();
        events.onServerStarted(server -> log.info("server started; hello from mc-lathe"));
        events.onTick(server -> {
            if (server.tickCount() % ticksPerReport == 0) {
                log.info("tick " + server.tickCount());
            }
        });
        events.onPlayerJoin(player -> log.info(greeting + ", " + player.name()));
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
                    log.info("/poke run by " + sender.name() + ": poked " + target + " " + times + " time(s)");
                    sender.reply("poked " + target + " " + times + " time(s)");
                });
    }
}
