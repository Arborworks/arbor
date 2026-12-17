package dev.danielstephenson.arbor.example;

import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.BossBar;
import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.Box;
import dev.danielstephenson.arbor.api.Commands;
import dev.danielstephenson.arbor.api.EntityHandle;
import dev.danielstephenson.arbor.api.DataStore;
import dev.danielstephenson.arbor.api.DialogSpec;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModConfig;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.ScreenEvents;
import dev.danielstephenson.arbor.api.ScreenSession;
import dev.danielstephenson.arbor.api.Scheduler;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiScreen;
import dev.danielstephenson.arbor.api.ServerStats;
import dev.danielstephenson.arbor.api.Text;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The example server mod: logs every server event, has a config file (config/hello-arbor.properties),
 * {@code /hello [name]}, an operator-only {@code /poke <player> [times]}, keeps blocks at or below a
 * configured height from being broken and drops chat messages containing a configured word.
 * It also shows the scheduler, messages (chat, action bar, title), permission levels, persistent
 * server data (a start counter), player leave and a cancellable block place. {@code /mark} saves where
 * you stand in per-player data and {@code /back} teleports you there (across dimensions too), unless
 * the spot is blocked now: then it says so and changes nothing.
 */
public final class HelloArbor implements ArborMod {
    static final String MARK = "mark";
    /** Blocks a player can stand in; anything else at the feet counts as blocked. */
    static final Set<String> PASSABLE = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

    @Override
    public String id() {
        return "hello-arbor";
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
        float maxGenericDamage = config.getInt("cancel-generic-damage-above", 1000);
        String denyUseItem = config.get("deny-use-item", "");
        log.info("loaded (greeting=\"" + greeting + "\", report every " + reportSeconds + " s, side " + context.side()
                + ", game " + context.gameVersion() + ")");

        Events events = context.events();
        events.onServerStarted(server -> {
            log.info("server started; hello from arbor");
            // Persistent data: survives restarts, kept in arbor-data/hello-arbor/server.properties
            DataStore data = context.serverData();
            int starts = Integer.parseInt(data.get("starts", "0")) + 1;
            data.set("starts", Integer.toString(starts));
            log.info("server start #" + starts + " (from mod data)");
            // Named data (its own file, arbor-data/hello-arbor/starts.properties): the record and the counter
            // change in one atomic save; removeAll keeps only the last two records.
            DataStore history = context.data("starts");
            history.setAll(Map.of("start." + starts, "ok", "last", Integer.toString(starts)));
            history.removeAll(Set.of("start." + (starts - 2)));
            long kept = history.keys().stream().filter(k -> k.startsWith("start.")).count();
            log.info("named data: last=" + history.get("last", "?") + ", " + kept + " start(s) kept, "
                    + context.knownPlayers().size() + " known player(s)");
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
                player.sendMessage(greeting + ", " + player.name() + "! This server runs arbor.");
                player.sendActionBar("arbor action bar for " + player.name());
                player.sendTitle("arbor", "hello " + player.name());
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
        events.onPlayerDeath(d -> {
            log.info(d.player().name() + " died: " + d.message() + " (" + d.damageType() + "), killer "
                    + d.killer().map(Player::name).orElse("none"));
            // PlayerDeath.addDrop: two berry pies on top of the inventory the game drops
            context.content().item("hello-arbor:pie").ifPresent(pie -> d.addDrop(pie, 2));
        });
        events.onPlayerRespawn(p -> log.info(p.name() + " respawned at " + p.location()));
        events.onBeforeEntityDamage(e -> {
            if (!e.entity().isPlayer()) {
                return;
            }
            String who = e.entity().player().orElseThrow().name();
            if (e.attacker().isPresent() || e.directAttacker().isPresent()) {
                log.info("damage to " + who + " by attacker " + e.attacker().map(Object::toString).orElse("none")
                        + ", direct " + e.directAttacker().map(Object::toString).orElse("none"));
            }
            if (e.damageType().equals("minecraft:generic") && e.amount() > maxGenericDamage) {
                e.cancel();
                log.info("cancelled " + e.amount() + " " + e.damageType() + " damage to " + who + " ("
                        + e.entity().typeId() + " " + e.entity().uuid() + ", limit " + maxGenericDamage + ")");
            } else {
                log.info("allowed " + e.amount() + " " + e.damageType() + " damage to " + who);
            }
        });
        events.onEntityDeath(d -> log.info("entity died: " + d.entity().typeId() + " " + d.entity().uuid()
                + ", killer " + d.killer().map(Player::name).orElse("none") + ", " + d.damageType()));
        events.onBeforeItemUse(e -> {
            String what = e.item().id() + " x" + e.item().count() + " (" + e.handType() + ")";
            if (!denyUseItem.isEmpty() && e.item().id().equals(denyUseItem)) {
                e.cancel();
                log.info("refused " + e.player().name() + " using " + what);
            } else {
                log.info(e.player().name() + " uses " + what + ", arbor id " + e.item().arborId().orElse("none"));
            }
        });
        events.onEntityInteract(e -> log.info(e.player().name() + " interacts with " + e.entity().typeId()
                + " " + e.entity().uuid()));
        events.onServerStopping(server -> log.info("server stopping after " + server.tickCount() + " ticks"));
        if (logBlocks) {
            events.onBlockUse(e -> log.info(e.player().name() + " used block at " + e.pos()));
            events.onBlockBreak(e -> log.info(e.player().name() + " broke block at " + e.pos()
                    + " in " + e.dimension() + ", chunk " + e.chunk()));
        }
        events.onChat(msg -> log.info("chat from " + msg.player().name() + ": " + msg.text()));
        events.onBeforeBlockBreak(e -> {
            if (e.pos().y() <= protectY) {
                e.cancel();
                log.info("kept block at " + e.pos() + " (protected, y <= " + protectY + "), " + e.player().name() + " may not break it");
            }
        });
        events.onBeforeChat(msg -> {
            if (!blockedWord.isEmpty() && msg.text().toLowerCase(Locale.ROOT).contains(blockedWord)) {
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
        // /hello-ui: a server-driven screen (label, text field, buttons); the player's clicks come back here
        commands.command("hello-ui").executes(sender -> {
            Player player = sender.player().orElse(null);
            if (player == null) {
                sender.reply("Only a player can open a screen.");
                return;
            }
            ScreenSession screen = player.openScreen(helloScreen("Type a name and press Say hello."), helloEvents(log));
            log.info("ui-server: /hello-ui for " + player.name() + ": " + screen.status());
            if (!screen.isOpen()) {
                sender.reply("Server screens need Arbor on your client (" + screen.status() + ").");
            }
        });
        // /hello-dialog: a form on an unmodified client (the game's own dialog screen); the answer comes back here
        commands.command("hello-dialog").executes(sender -> {
            Player player = sender.player().orElse(null);
            if (player == null) {
                sender.reply("Only a player can open a dialog.");
                return;
            }
            DialogSpec spec = DialogSpec.builder("Hello dialog")
                    .body("A form shown with the game's own dialog screen. No client mod needed.")
                    .text("name", "Your name", "", 16)
                    .toggle("loud", "Shout it", false)
                    .number("times", "Times", 1, 5, 1, 1)
                    .options("mood", "Mood", "calm", new DialogSpec.Option("calm", "Calm"), new DialogSpec.Option("happy", "Happy"))
                    .button("hello", "Say hello")
                    .button("cancel", "Cancel")
                    .build();
            player.showDialog(spec, answer -> log.info("dialog-demo: " + answer.player().name() + " pressed " + answer.button()
                    + " name=" + answer.text("name") + " loud=" + answer.flag("loud") + " times=" + answer.number("times")
                    + " mood=" + answer.text("mood")));
            log.info("dialog-demo: /hello-dialog for " + player.name() + ": shown");
        });
        // /permtest (node hello-arbor.permtest, op level 2 by default) and /richtest (rich text with a click and a hover)
        commands.command("permtest").permission("hello-arbor.permtest", 2).executes(sender ->
                log.info("perm test: ran by " + sender.name()));
        commands.command("permcheck").executes(sender -> sender.player().ifPresent(p -> log.info("perm check: "
                + p.name() + " hello-arbor.permtest=" + p.hasPermission("hello-arbor.permtest")
                + " hello-arbor.open=" + p.hasPermission("hello-arbor.open", 0))));
        commands.command("richtest").executes(sender -> {
            Text message = Text.literal("rich-test ").color("gold").bold()
                    .append(Text.literal("[click me]").color("#55ffff").underline()
                            .runCommand("/hello Clicked").hover("runs /hello"))
                    .append(" and ")
                    .append(Text.literal("[docs]").openUrl("https://example.com/arbor").hover(Text.literal("opens a link").italic()));
            sender.reply(message);
            sender.player().ifPresent(p -> p.sendMessage(Text.literal("rich-test second message").color("green")));
            log.info("rich test: sent " + message.plain());
        });
        // /arbortree: subcommands, nested subcommands, a Choice argument, per-literal permission and aliases
        // (proven by check.sh from the console and from a level-0 bot; each handler logs "cmd test: ...")
        commands.command("arbortree")
                .literal("tame", c -> c.executes(sender -> cmdTest(log, sender, "tame by " + sender.name())))
                .literal("rename", c -> c.argument("name", ArgType.WORD).executes(sender ->
                        cmdTest(log, sender, "rename to " + sender.args().string("name"))))
                .literal("mode", c -> c.argument("kind", ArgType.choice("wild", "tame", "sit"))
                        .optionalArgument("note", ArgType.TEXT).executes(sender -> cmdTest(log, sender,
                                "mode " + sender.args().string("kind") + (sender.args().has("note")
                                        ? " note " + sender.args().string("note") : ""))))
                .literal("config", c -> c
                        .literal("set", s -> s.argument("key", ArgType.choice("speed", "color")).argument("value", ArgType.TEXT)
                                .executes(sender -> cmdTest(log, sender, "config set " + sender.args().string("key")
                                        + " = " + sender.args().string("value"))))
                        .literal("get", g -> g.argument("key", ArgType.choice("speed", "color")).executes(sender ->
                                cmdTest(log, sender, "config get " + sender.args().string("key")))))
                .literal("admin", c -> c.permission(2).literal("wipe", w -> w.executes(sender ->
                        cmdTest(log, sender, "admin wipe by " + sender.name()))))
                .alias("atree")
                .executes(sender -> cmdTest(log, sender, "root, no subcommand"));
        commands.alias("at", "arbortree");
        // /suggestdemo <who>: dynamic tab completion (SuggestionProvider): known players plus two fixed words;
        // /suggestboom <x>: a provider that throws (logged once, no suggestions)
        commands.command("suggestdemo").argument("who", ArgType.WORD)
                .suggests((sender, partial) -> {
                    java.util.List<String> names = new java.util.ArrayList<>(context.server().knownPlayerNames());
                    names.add("Zeta");
                    names.add("Zeta");
                    return names;
                }).executes(sender -> cmdTest(log, sender, "suggestdemo " + sender.args().string("who")));
        commands.command("suggestboom").argument("x", ArgType.WORD)
                .suggests((sender, partial) -> { throw new IllegalStateException("suggestion test failure"); })
                .executes(sender -> cmdTest(log, sender, "suggestboom " + sender.args().string("x")));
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
        // Network: answer the client mod's ping on hello/ping with a pong on hello/pong
        context.network().onPlayerReady(p -> log.info("network ready: " + p.name() + " runs Arbor"));
        context.network().onMessageFromPlayer("hello/ping", (p, msg) -> {
            log.info("ping from " + p.name() + ": " + msg.text());
            boolean sent = context.network().sendToPlayer(p, "hello/pong", "pong for " + p.name() + " (server tick " + context.server().tickCount() + ")");
            log.info("pong sent to " + p.name() + ": " + sent);
        });
        // Feature policy for the client minimap mod: off|surface (config minimap-policy, default surface); the
        // client key N flips it, which re-sends the policy to every Arbor player.
        String[] minimap = {context.config().get("minimap-policy", "surface")};
        context.network().setFeaturePolicy("minimap", minimap[0]);
        log.info("minimap policy set to " + minimap[0]);
        context.network().onMessageFromPlayer("hello/minimap", (p, msg) -> {
            minimap[0] = minimap[0].equals("off") ? "surface" : "off";
            context.network().setFeaturePolicy("minimap", minimap[0]);
            log.info("minimap policy flipped to " + minimap[0] + " by " + p.name());
        });
        // A virtual item (design A0): an emerald with a name, a pack model and lore; nothing is registered,
        // so a vanilla client holds it and the world stays valid without this mod. /ruby [player] [count].
        ItemHandle ruby = context.content().item("hello-arbor:ruby", ItemSpec.stand("minecraft:emerald")
                .name("Ruby").model("hello-arbor:ruby").lore("Made by hello-arbor.", "A virtual item.").maxStack(16));
        commands.command("ruby").optionalArgument("target", ArgType.PLAYER).optionalArgument("count", ArgType.INTEGER)
                .executes(sender -> {
                    Optional<Player> target = sender.args().has("target")
                            ? Optional.of(sender.args().player("target")) : sender.player();
                    if (target.isEmpty()) {
                        sender.reply("Name a player: /ruby <player> [count].");
                        return;
                    }
                    int count = sender.args().has("count") ? Math.max(1, Math.min(64, sender.args().integer("count"))) : 1;
                    sender.reply(ruby.give(target.get(), count) ? "Gave " + count + " ruby to " + target.get().name()
                            : "Could not give the ruby.");
                });
        // Food (A6): paper that a vanilla client eats like food and draws as a head (the player_head model plus a
        // profile skin), leaving a bowl and giving Speed. The skin URL is a placeholder with no texture behind it,
        // so clients show the default skin; a real mod uses the textures value of a real head. /pie [player].
        String skin = Base64.getEncoder().encodeToString(
                "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/arbor-example\"}}}"
                        .getBytes(StandardCharsets.UTF_8));
        ItemHandle pie = context.content().item("hello-arbor:pie", ItemSpec.stand("minecraft:paper").name("Berry Pie")
                .model("minecraft:player_head").profileTexture(skin)
                .food(6, 4.8f).alwaysEdible().eatSeconds(2).useRemainder("minecraft:bowl").consumeEffect("minecraft:speed", 30, 0));
        // Player.inventory / shrinkSlot / dropItem and ItemHandle.matches
        commands.command("arborinv").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            for (var v : target.inventory()) {
                log.info("inventory slot " + v.slot() + ": " + v.id() + " x" + v.count() + " arbor " + v.arborId().orElse("-")
                        + " pie " + pie.matches(v));
            }
            log.info("inventory done: " + target.inventory().size() + " stack(s)");
        });
        commands.command("arborshrinkslot").permission(2).argument("target", ArgType.PLAYER)
                .argument("slot", ArgType.INTEGER).argument("count", ArgType.INTEGER).executes(sender -> {
                    try {
                        log.info("shrank slot by " + sender.args().player("target")
                                .shrinkSlot(sender.args().integer("slot"), sender.args().integer("count")));
                    } catch (IllegalArgumentException e) {
                        log.info("shrinkSlot refused: " + e.getMessage());
                    }
                });
        commands.command("arbordrop").permission(2).argument("target", ArgType.PLAYER)
                .argument("count", ArgType.INTEGER).executes(sender -> {
                    sender.args().player("target").dropItem(pie, sender.args().integer("count"));
                    log.info("dropped pies at " + sender.args().player("target").name());
                });
        // ModConfig.reload: /arborconfig shows the live value, /arbor reload hello-arbor re-reads the file
        config.onReload(c -> log.info("config reloaded: report-every-seconds=" + c.getInt("report-every-seconds", 30)
                + " greeting=" + c.get("greeting", "welcome")));
        commands.command("arborconfig").permission(2).executes(sender ->
                log.info("config now: report-every-seconds=" + config.getInt("report-every-seconds", 30)));
        commands.command("pie").optionalArgument("target", ArgType.PLAYER).executes(sender -> {
            Optional<Player> target = sender.args().has("target") ? Optional.of(sender.args().player("target")) : sender.player();
            if (target.isEmpty()) {
                sender.reply("Name a player: /pie <player>.");
                return;
            }
            sender.reply(pie.give(target.get(), 1) ? "Gave a Berry Pie to " + target.get().name() : "Could not give the pie.");
            int learned = target.get().awardRecipes("hello-arbor:pie_from_berries");
            log.info(target.get().name() + " learned " + learned + " pie recipe(s)");
        });
        // Recipes (A7): written into data pack arbor/hello-arbor before the server reads its packs. A virtual result
        // comes out with its components, so a crafted pie is the same as a given one; the bread is a vanilla result.
        context.content().shaped("hello-arbor:pie_from_berries", pie.id(), 1, List.of("bb", "ww"),
                Map.of('b', "minecraft:sweet_berries", 'w', "minecraft:wheat"));
        context.content().shapeless("hello-arbor:ruby_from_emerald", ruby.id(), 1, "minecraft:emerald", "minecraft:redstone");
        context.content().shapeless("hello-arbor:quick_bread", "minecraft:bread", 1, "minecraft:wheat", "minecraft:wheat");
        log.info("recipes defined: " + context.content().recipeIds());
        // Showcase (client key -> network -> server -> virtual item -> item event -> network -> client HUD):
        // the client mod asks for a ruby on hello/ruby-request, gets one, and hears back when it uses it.
        context.network().onMessageFromPlayer("hello/ruby-request", (p, msg) -> {
            boolean given = ruby.give(p, 1);
            log.info("ruby requested by " + p.name() + " over the network; given: " + given);
            context.network().sendToPlayer(p, "hello/ruby", given ? "the server gave you a Ruby" : "no ruby this time");
        });
        events.onBeforeItemUse(e -> {
            if (e.item().arborId().filter(ruby.id()::equals).isPresent() && context.network().hasArbor(e.player())) {
                log.info(e.player().name() + " used the " + ruby.id() + "; telling their client");
                context.network().sendToPlayer(e.player(), "hello/ruby", "you used the Ruby (" + ruby.id() + ")");
            }
        });
        // Item access: /arborhand <player>, /arborgive <player> <count> <item>, /arbortake <player> <count> <item>
        commands.command("arborhand").argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            log.info("hand of " + target.name() + ": " + target.heldItem());
            sender.reply("hand: " + target.heldItem());
        });
        commands.command("arborgive").permission(2).argument("target", ArgType.PLAYER)
                .argument("count", ArgType.INTEGER).argument("item", ArgType.TEXT).executes(sender -> {
                    Player target = sender.args().player("target");
                    try {
                        target.give(sender.args().string("item"), sender.args().integer("count"));
                        log.info("gave " + target.name() + " " + sender.args().integer("count") + " " + sender.args().string("item"));
                    } catch (IllegalArgumentException e) {
                        log.info("could not give: " + e.getMessage());
                    }
                });
        commands.command("arbortake").permission(2).argument("target", ArgType.PLAYER)
                .argument("count", ArgType.INTEGER).argument("item", ArgType.TEXT).executes(sender -> {
                    Player target = sender.args().player("target");
                    int taken = target.take(sender.args().string("item"), sender.args().integer("count"));
                    log.info("took " + taken + " of " + sender.args().string("item") + " from " + target.name());
                });
        // Arbor-id item access: /arbortakeid, /arborcountid, /arborshrink, and the offline name lookup /arborknown
        commands.command("arbortakeid").permission(2).argument("target", ArgType.PLAYER)
                .argument("count", ArgType.INTEGER).argument("item", ArgType.TEXT).executes(sender -> {
                    int taken = sender.args().player("target").takeArbor(sender.args().string("item"), sender.args().integer("count"));
                    log.info("took " + taken + " of arbor id " + sender.args().string("item"));
                });
        commands.command("arborcountid").permission(2).argument("target", ArgType.PLAYER)
                .argument("item", ArgType.TEXT).executes(sender -> log.info("counted "
                        + sender.args().player("target").countArbor(sender.args().string("item")) + " of arbor id "
                        + sender.args().string("item")));
        commands.command("arborshrink").permission(2).argument("target", ArgType.PLAYER)
                .argument("count", ArgType.INTEGER).executes(sender -> log.info("shrank held by "
                        + sender.args().player("target").shrinkHeld(sender.args().integer("count"))));
        // EntityHandle: spawn, name, tag, teleport, look up by uuid, find near, toggle AI/invulnerable/persistent
        commands.command("arborentity").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            var server = context.server();
            Location at = sender.args().player("target").location();
            Optional<EntityHandle> spawned = server.spawn("minecraft:pig", at);
            if (spawned.isEmpty()) {
                log.info("entity test: spawn failed");
                return;
            }
            EntityHandle pig = spawned.get();
            log.info("entity test: spawned " + pig.typeId() + " alive " + pig.alive() + " at " + pig.location().blockPos()
                    + " in " + pig.location().dimension());
            pig.setCustomName("Rosie");
            log.info("entity test: name " + pig.customName().orElse("none") + " visible " + pig.customNameVisible());
            log.info("entity test: tag added " + pig.addTag("arbor_pet") + " again " + pig.addTag("arbor_pet")
                    + " has " + pig.hasTag("arbor_pet") + " tags " + pig.tags() + " removed " + pig.removeTag("arbor_pet")
                    + " has " + pig.hasTag("arbor_pet"));
            pig.addTag("arbor_pet");
            Location far = new Location(at.dimension(), at.x() + 40, at.y(), at.z(), 0f, 0f);
            log.info("entity test: teleport " + pig.teleport(far) + " now " + pig.location().blockPos());
            Optional<EntityHandle> byUuid = server.entity(pig.uuid());
            log.info("entity test: lookup by uuid " + byUuid.isPresent() + " same " + byUuid.map(h -> h.uuid().equals(pig.uuid())).orElse(false)
                    + " unknown " + server.entity(java.util.UUID.randomUUID()).isPresent());
            long near = server.entitiesNear(far, 2).stream().filter(h -> h.uuid().equals(pig.uuid())).count();
            long notNear = server.entitiesNear(at, 2).stream().filter(h -> h.uuid().equals(pig.uuid())).count();
            log.info("entity test: near far " + near + " near origin " + notNear);
            log.info("entity test: persistent before " + pig.persistent() + " set " + pig.setPersistent(true) + " now " + pig.persistent()
                    + " cleared " + pig.setPersistent(false) + " now " + pig.persistent());
            log.info("entity test: ai before " + pig.aiEnabled() + " set " + pig.setAiEnabled(false) + " now " + pig.aiEnabled());
            log.info("entity test: invulnerable before " + pig.invulnerable());
            pig.setInvulnerable(true);
            log.info("entity test: invulnerable now " + pig.invulnerable());
            EntityHandle me = server.entity(sender.args().player("target").uuid()).orElseThrow();
            log.info("entity test: player handle persistent " + me.setPersistent(true) + " ai " + me.setAiEnabled(false));
            pig.clearCustomName();
            log.info("entity test: name cleared " + pig.customName().isEmpty() + " visible " + pig.customNameVisible());
            log.info("entity test: spawn unknown type " + server.spawn("minecraft:no_such_thing", at).isPresent());
        });
        commands.command("arborknown").permission(2).argument("name", ArgType.TEXT).executes(sender -> log.info(
                "known player " + sender.args().string("name") + ": " + context.server().playerId(sender.args().string("name"))));
        serverReach(context);
        WorldApiProof.register(context);
        // /mark and /back: per-player data, teleport, block lookup
        commands.command("mark").executes(sender -> {
            Optional<Player> who = sender.player();
            if (who.isEmpty()) {
                sender.reply("Only players can mark a spot.");
                return;
            }
            Player p = who.get();
            Location here = p.location();
            context.playerData(p.uuid()).set(MARK, encode(here));
            sender.reply("Marked: " + here);
            log.info("mark of " + p.name() + " set at " + here);
        });
        commands.command("back").executes(sender -> {
            Optional<Player> who = sender.player();
            if (who.isEmpty()) {
                sender.reply("Only players can go back.");
                return;
            }
            Player p = who.get();
            Optional<Location> mark = context.playerData(p.uuid()).get(MARK).flatMap(HelloArbor::decode);
            if (mark.isEmpty()) {
                sender.reply("Nothing marked yet. Use /mark first.");
                log.info(p.name() + " has no mark");
                return;
            }
            Location to = mark.get();
            String feet = context.server().blockAt(to).orElse("no such dimension");
            if (!PASSABLE.contains(feet)) {
                sender.reply("Your mark at " + to + " is blocked (" + feet + "). Not teleporting; nothing was changed.");
                log.info("mark of " + p.name() + " is blocked (" + feet + "), not teleported");
                return;
            }
            Location from = p.location();
            if (!p.teleport(to)) {
                sender.reply("Could not take you back to " + to + ".");
                log.info("teleport of " + p.name() + " to " + to + " failed");
                return;
            }
            log.info("took " + p.name() + " back from " + from + " to " + to + "; now at " + p.location());
        });
    }

    /**
     * Server reach: a refusable block interaction, an area with enter and leave, and server display that
     * vanilla clients show (a boss bar and the scoreboard sidebar): {@code /arborbar <player> <percent>},
     * {@code /arborbaroff}, {@code /arborside <text>}, {@code /arborsideoff}.
     */
    private static void serverReach(ModContext context) {
        ModLogger log = context.logger();
        String denyBlock = context.config().get("deny-interact-block", "");
        Events events = context.events();
        events.onBeforeBlockInteract(e -> {
            String what = e.blockId() + " at " + e.pos() + " (" + e.dimension() + ", " + e.handType() + ")";
            if (!denyBlock.isEmpty() && e.blockId().equals(denyBlock)) {
                e.cancel();
                log.info("refused " + e.player().name() + " interacting with " + what);
            } else {
                log.info(e.player().name() + " interacts with " + what);
            }
        });
        // A refusable entity click: a tag marks what this mod protects (the shape a claims mod or a taming mod uses)
        events.onBeforeEntityInteract(e -> {
            String what = e.target().typeId() + " " + e.target().uuid() + " with " + e.item().id() + " (" + e.handType() + ")";
            if (e.target().hasTag("arbor_hands_off")) {
                e.cancel();
                log.info("refused " + e.player().name() + " interacting with " + what);
            } else {
                log.info("allowed " + e.player().name() + " interacting with " + what);
            }
        });
        // World protection: a box ("x1,y1,z1,x2,y2,z2", any corner order) that explosions, pistons and fire may not touch
        Box protectedBox = parseBox(context.config().get("protect-box", ""));
        if (protectedBox != null) {
            events.onBeforeExplosion(e -> {
                int before = e.blocks().size();
                e.blocks().removeIf(protectedBox::contains);
                if (before != e.blocks().size()) {
                    log.info("explosion at " + e.center().blockPos() + " spared " + (before - e.blocks().size())
                            + " protected block(s), " + e.blocks().size() + " left to break");
                }
            });
            events.onBeforePistonMove(e -> {
                boolean touches = protectedBox.contains(e.pos()) || e.destroyed().stream().anyMatch(protectedBox::contains)
                        || e.moved().stream().anyMatch(b -> protectedBox.contains(b) || protectedBox.contains(shift(b, e.direction())));
                if (touches) {
                    e.cancel();
                    log.info("refused piston at " + e.pos() + " moving " + e.moved().size() + " block(s) " + e.direction()
                            + " (protected)");
                }
            });
            events.onBeforeFireSpread(e -> {
                if (protectedBox.contains(e.pos())) {
                    e.cancel();
                    log.info("refused fire " + e.kind() + " at " + e.pos() + " (" + e.blockId() + ", protected)");
                }
            });
        }
        String denyContainer = context.config().get("deny-container-title", "");
        events.onBeforeContainerOpen(e -> {
            if (!denyContainer.isEmpty() && e.title().equals(denyContainer)) {
                e.cancel();
                log.info("refused " + e.player().name() + " opening \"" + e.title() + "\" at " + e.pos().map(Object::toString).orElse("no block"));
            }
        });
        events.onContainerOpen(e -> log.info(e.player().name() + " opened " + e.menuType() + " \"" + e.title()
                + "\" at " + e.pos().map(Object::toString).orElse("no block")));
        Box demo = Box.of(100, -64, 100, 104, 320, 104);
        events.onEnterArea("demo-area", Location.OVERWORLD, demo,
                p -> log.info(p.name() + " entered area demo-area at " + p.location().blockPos()));
        events.onLeaveArea("demo-area", Location.OVERWORLD, demo,
                p -> log.info(p.name() + " left area demo-area at " + p.location().blockPos()));
        Commands commands = context.commands();
        commands.command("arborbar").permission(2).argument("target", ArgType.PLAYER)
                .argument("percent", ArgType.INTEGER).executes(sender -> {
                    Player target = sender.args().player("target");
                    int percent = sender.args().integer("percent");
                    BossBar bar = context.server().bossBar("hello-arbor:demo").title("Arbor demo bar")
                            .color(BossBar.Color.GREEN).style(BossBar.Style.NOTCHED_10)
                            .progress(percent / 100f).show(target);
                    log.info("boss bar " + bar.id() + " shown to " + target.name() + " at " + percent + "%");
                });
        commands.command("arborbaroff").permission(2).executes(sender -> {
            context.server().bossBar("hello-arbor:demo").remove();
            log.info("boss bar hello-arbor:demo removed");
        });
        commands.command("arborside").permission(2).argument("text", ArgType.TEXT).executes(sender -> {
            String text = sender.args().string("text");
            context.server().sidebar().title("Arbor sidebar").lines("first line", "second line", text);
            log.info("sidebar set with line \"" + text + "\"");
        });
        commands.command("arborsideoff").permission(2).executes(sender -> {
            context.server().sidebar().clear();
            log.info("sidebar cleared");
        });
        playerSidebars(context);
        holograms(context);
        petsAiPack(context);
        effects(context);
        models(context);
        mapImages(context);
        serverFacts(context);
    }

    /**
     * Sounds and particles for vanilla clients: {@code /arborfx <player>} plays a sound and spawns particles for everyone
     * near the player, {@code /arborfxprivate <player>} sends one player a custom-id sound and particles only;
     * proved by scripts/run-test-server.sh (the bots read the packets).
     */
    private static void effects(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        commands.command("arborfx").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Location at = sender.args().player("target").location();
            var fx = context.server().effects();
            int heard = fx.playSound(at, "minecraft:entity.experience_orb.pickup",
                    dev.danielstephenson.arbor.api.Effects.Channel.PLAYERS, 1f, 1.5f);
            int saw = fx.spawnParticles(new Location(at.dimension(), at.x(), at.y() + 1, at.z(), 0f, 0f),
                    "minecraft:flame", 12, 0.5, 0.5, 0.5, 0.02);
            log.info("fx sent: sound to " + heard + " players, particles to " + saw);
        });
        commands.command("arborfxprivate").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            var fx = context.server().effects();
            fx.playSound(target, "arbor:custom.ding", 0.8f, 1f);
            fx.spawnParticles(target, target.location(), "minecraft:happy_villager", 7, 0.3, 0.3, 0.3, 0.0);
            log.info("fx private sent to " + target.name());
        });
        commands.command("arborfxbad").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            Location at = target.location();
            var fx = context.server().effects();
            var master = dev.danielstephenson.arbor.api.Effects.Channel.MASTER;
            Runnable[] bad = {
                    () -> fx.playSound(at, "Not A Sound!", master, 1f, 1f),
                    () -> fx.playSound(at, null, master, 1f, 1f),
                    () -> fx.playSound(at, "minecraft:block.note_block.bell", master, -1f, 1f),
                    () -> fx.playSound(at, "minecraft:block.note_block.bell", master, 1f, 3f),
                    () -> fx.playSound(new Location("minecraft:nowhere", 0, 0, 0, 0f, 0f), "minecraft:block.anvil.land", master, 1f, 1f),
                    () -> fx.playSound(new Location(at.dimension(), Double.NaN, 0, 0, 0f, 0f), "minecraft:block.anvil.land", master, 1f, 1f),
                    () -> fx.spawnParticles(at, "minecraft:not_a_particle", 1, 0, 0, 0, 0),
                    () -> fx.spawnParticles(at, "minecraft:dust", 1, 0, 0, 0, 0),
                    () -> fx.spawnParticles(at, "minecraft:flame", 0, 0, 0, 0, 0),
                    () -> fx.spawnParticles(at, "minecraft:flame", 501, 0, 0, 0, 0),
                    () -> fx.spawnParticles(at, "minecraft:flame", 1, -1, 0, 0, 0),
                    () -> fx.spawnParticles(at, "minecraft:flame", 1, 0, 0, 0, 11)};
            int refused = 0;
            for (Runnable r : bad) {
                try {
                    r.run();
                } catch (IllegalArgumentException e) {
                    refused++;
                }
            }
            log.info("fx bad input refused " + refused + " of " + bad.length);
        });
    }

    /** A 128 x 128 test picture: a diagonal gradient, or (inverted) its opposite, with a transparent corner. */
    private static int[] testPicture(boolean inverted) {
        int[] argb = new int[dev.danielstephenson.arbor.api.MapImages.SIZE * dev.danielstephenson.arbor.api.MapImages.SIZE];
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                int r = inverted ? 255 - x * 2 : x * 2;
                int g = inverted ? y * 2 : 255 - y * 2;
                argb[y * 128 + x] = x < 8 && y < 8 ? 0 : 0xFF000000 | (r << 16) | (g << 8) | 0x40;
            }
        }
        return argb;
    }

    /**
     * Picture maps: {@code /arbormap <player>} makes a picture map and gives it, {@code /arbormapagain} redraws the same id,
     * {@code /arbormapbad <player>} proves the refusals. Proved by scripts/run-test-server.sh (not yet run; see CHANGELOG).
     */
    private static void mapImages(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        dev.danielstephenson.arbor.api.MapImage[] made = new dev.danielstephenson.arbor.api.MapImage[1];
        commands.command("arbormap").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            var maps = context.server().mapImages();
            made[0] = maps.create(testPicture(false));
            boolean gave = made[0].give(target, "Arbor test picture", java.util.List.of("made by the example mod"));
            log.info("map made: id " + made[0].id() + " given " + gave + " found " + maps.get(made[0].id()).isPresent());
        });
        commands.command("arbormapagain").permission(2).executes(sender -> {
            if (made[0] == null) {
                log.info("map again: none made");
                return;
            }
            made[0].setPixels(testPicture(true));
            log.info("map redrawn: id " + made[0].id());
        });
        commands.command("arbormapfind").permission(2).argument("id", ArgType.INTEGER).executes(sender -> {
            int id = sender.args().integer("id");
            log.info("map find: id " + id + " found " + context.server().mapImages().get(id).isPresent());
        });
        commands.command("arbormapbad").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            var maps = context.server().mapImages();
            Runnable[] bad = {
                    () -> maps.create(null),
                    () -> maps.create(new int[10]),
                    () -> made[0].setPixels(new int[3]),
                    () -> made[0].give(null, "x", null),
                    () -> made[0].give(target, "x".repeat(65), null),
                    () -> made[0].give(target, null, java.util.List.of("a\nb"))};
            int refused = 0;
            for (Runnable r : bad) {
                try {
                    r.run();
                } catch (IllegalArgumentException e) {
                    refused++;
                }
            }
            // unknown ids are never handed out: the next id (nobody has made it; id 0 is this mod's own map in a fresh world), a far one and a negative one.
            // That an EXISTING map this mod did not make is refused is checked on the ownership rule in ReachChecks (MapRules.isMarked), not here.
            boolean none = maps.get(made[0].id() + 1).isEmpty() && maps.get(999_999).isEmpty() && maps.get(-1).isEmpty();
            log.info("map bad input refused " + refused + " of " + bad.length + ", foreign ids refused " + none);
        });
    }

    /** Holograms: floating text packets for vanilla clients (test: {@code /arborholo*}, proved by scripts/run-test-server.sh). */
    private static void holograms(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        dev.danielstephenson.arbor.api.Hologram[] holo = new dev.danielstephenson.arbor.api.Hologram[1];
        commands.command("arborholo").permission(2).argument("target", ArgType.PLAYER)
                .argument("text", ArgType.TEXT).executes(sender -> {
                    Player target = sender.args().player("target");
                    String text = sender.args().string("text");
                    try {
                        if (holo[0] == null || holo[0].removed()) {
                            Location at = target.location();
                            holo[0] = context.server().holograms().create(
                                    new Location(at.dimension(), at.x(), at.y() + 2, at.z(), 0f, 0f), text);
                            log.info("hologram made: " + text);
                        } else {
                            holo[0].setText(text);
                            log.info("hologram text set: " + text);
                        }
                    } catch (IllegalArgumentException | IllegalStateException e) {
                        log.info("hologram refused: " + e.getMessage());
                    }
                });
        commands.command("arborchunk").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Location at = sender.args().player("target").location();
            var server = context.server();
            String dim = at.dimension();
            int cx = Math.floorDiv((int) Math.floor(at.x()), 16);
            int cz = Math.floorDiv((int) Math.floor(at.z()), 16);
            for (var kind : dev.danielstephenson.arbor.api.ChunkSurface.Kind.values()) {
                long t0 = System.nanoTime();
                var surface = server.chunkSurface(dim, cx, cz, kind);
                double ms = (System.nanoTime() - t0) / 1e6;
                if (surface.isEmpty()) {
                    log.info("chunk surface " + kind + ": EMPTY for the player's own chunk");
                    continue;
                }
                var cs = surface.get();
                long t1 = System.nanoTime();
                int match = 0;
                int colors = 0;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        double bx = cx * 16 + x;
                        double bz = cz * 16 + z;
                        String state = server.blockState(new Location(dim, bx, cs.top(x, z), bz, 0f, 0f)).orElse("?");
                        String above = server.blockState(new Location(dim, bx, cs.top(x, z) + 1, bz, 0f, 0f)).orElse("?");
                        boolean sameBlock = state.equals(cs.blockId(x, z)) || state.startsWith(cs.blockId(x, z) + "[");
                        boolean skyAbove = kind == dev.danielstephenson.arbor.api.ChunkSurface.Kind.MOTION_BLOCKING
                                ? !above.startsWith("minecraft:stone") : above.equals("minecraft:air")
                                || above.equals("minecraft:cave_air") || above.equals("minecraft:void_air");
                        if (x == 0 && z == 0) {
                            log.info("chunk surface sample " + kind + " top " + cs.top(x, z) + " " + cs.blockId(x, z) + " state " + state + " above " + above);
                        }
                        if (sameBlock && skyAbove) {
                            match++;
                        }
                        if (cs.color(x, z) > 0) {
                            colors++;
                        }
                    }
                }
                double msBlockState = (System.nanoTime() - t1) / 1e6;
                log.info("chunk surface " + kind + ": " + match + "/256 columns match blockState, " + colors + " with a map colour, "
                        + cs.palette().size() + " block ids " + cs.palette() + ", chunkSurface " + String.format("%.2f", ms)
                        + " ms, 512 blockState calls " + String.format("%.2f", msBlockState) + " ms");
            }
            boolean far = server.chunkSurface(dim, 100000, 100000, dev.danielstephenson.arbor.api.ChunkSurface.Kind.WORLD_SURFACE).isEmpty();
            boolean noDim = server.chunkSurface("minecraft:nowhere", 0, 0, dev.danielstephenson.arbor.api.ChunkSurface.Kind.WORLD_SURFACE).isEmpty();
            log.info("chunk surface: unloaded chunk empty " + far + ", unknown dimension empty " + noDim
                    + ", chunk still unloaded " + !server.isLoaded(new Location(dim, 1.6e6, 64, 1.6e6, 0f, 0f)));
        });
        commands.command("arborholomove").permission(2).argument("dx", ArgType.INTEGER).executes(sender -> {
            Location at = holo[0].location();
            holo[0].moveTo(new Location(at.dimension(), at.x() + sender.args().integer("dx"), at.y(), at.z(), 0f, 0f));
            log.info("hologram moved by " + sender.args().integer("dx"));
        });
        commands.command("arborhololook").permission(2).executes(sender -> {
            holo[0].billboard("vertical").background(0x80ff0000).scale(2f).shadow(true);
            log.info("hologram look set");
        });
        commands.command("arborholobad").permission(2).executes(sender -> {
            var holograms = context.server().holograms();
            Location here = holo[0].location();
            Runnable[] bad = {
                    () -> holograms.create(new Location(here.dimension(), Double.NaN, 0, 0, 0f, 0f), "x"),
                    () -> holograms.create(new Location("minecraft:nowhere", 0, 0, 0, 0f, 0f), "x"),
                    () -> holograms.create(here, ""),
                    () -> holo[0].scale(-1f),
                    () -> holo[0].billboard("sideways")};
            int refused = 0;
            for (Runnable r : bad) {
                try {
                    r.run();
                } catch (IllegalArgumentException e) {
                    refused++;
                }
            }
            log.info("hologram bad input refused " + refused + " of " + bad.length);
            int made = holograms.list().size();
            try {
                while (true) {
                    holograms.create(here, "cap");
                    made++;
                }
            } catch (IllegalStateException e) {
                log.info("hologram cap reached at " + made);
            }
            for (var h : holograms.list()) {
                if (h != holo[0]) {
                    h.remove();
                }
            }
            log.info("hologram extras removed, " + holograms.list().size() + " left");
        });
        commands.command("arborholooff").permission(2).executes(sender -> {
            holo[0].remove();
            log.info("hologram removed: " + holo[0].removed());
        });
    }

    /**
     * The pets AI pack: entity load/unload/remove events, per-entity data in a side file, pathfinding, owner and
     * sitting of tameable mobs. Entities tagged {@code aitest} (test: {@code /arborai*}, proved by
     * scripts/run-pets-ai-test.sh; also shows the data never reaches the entity's own saved data).
     */
    private static void petsAiPack(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        java.util.function.Function<EntityHandle, String> note = h -> context.entityData(h.uuid()).get("note").orElse("none");
        context.events().onEntityLoad(h -> {
            if (h.hasTag("aitest")) {
                log.info("ai load " + h.typeId() + " " + h.uuid() + " data=" + note.apply(h));
            }
        });
        context.events().onEntityUnload(h -> {
            if (h.hasTag("aitest")) {
                log.info("ai unload " + h.typeId() + " " + h.uuid() + " data=" + note.apply(h));
            }
        });
        context.events().onEntityRemove(h -> {
            if (h.hasTag("aitest")) {
                log.info("ai remove " + h.typeId() + " " + h.uuid() + " data=" + note.apply(h));
            }
        });
        java.util.function.Supplier<java.util.List<EntityHandle>> tagged = () -> {
            var found = new java.util.ArrayList<EntityHandle>();
            for (String dim : new String[] {"0,-60,0", "1000,-60,1000"}) {
                String[] xyz = dim.split(",");
                Location c = new Location("minecraft:overworld", Double.parseDouble(xyz[0]), Double.parseDouble(xyz[1]),
                        Double.parseDouble(xyz[2]), 0f, 0f);
                for (EntityHandle h : context.server().entitiesNear(c, 40)) {
                    if (h.hasTag("aitest") && found.stream().noneMatch(f -> f.uuid().equals(h.uuid()))) {
                        found.add(h);
                    }
                }
            }
            return found;
        };
        commands.command("arboraidata").permission(2).executes(sender -> {
            for (EntityHandle h : tagged.get()) {
                context.entityData(h.uuid()).set("note", "hello-" + h.typeId());
                log.info("ai data set " + h.typeId() + " " + h.uuid());
            }
            log.info("ai known " + context.knownEntities().size());
        });
        commands.command("arboraigo").permission(2).argument("dx", ArgType.INTEGER).executes(sender -> {
            for (EntityHandle h : tagged.get()) {
                if (h.typeId().equals("minecraft:pig")) {
                    Location at = h.location();
                    boolean ok = h.moveTo(new Location(at.dimension(), at.x() + sender.args().integer("dx"), at.y(), at.z(), 0f, 0f), 1.0);
                    log.info("ai moveTo " + ok + " moving " + h.moving());
                }
            }
        });
        commands.command("arboraipos").permission(2).executes(sender -> {
            for (EntityHandle h : tagged.get()) {
                Location at = h.location();
                log.info("ai pos " + h.typeId() + " x=" + (int) at.x() + " moving=" + h.moving());
            }
        });
        commands.command("arboraistop").permission(2).executes(sender -> {
            for (EntityHandle h : tagged.get()) {
                log.info("ai stopMoving " + h.typeId() + " " + h.stopMoving());
            }
        });
        commands.command("arboraiown").permission(2).argument("owner", ArgType.WORD).executes(sender -> {
            java.util.UUID owner = java.util.UUID.fromString(sender.args().string("owner"));
            for (EntityHandle h : tagged.get()) {
                boolean set = h.setOwner(owner);
                boolean sat = h.setSitting(true);
                log.info("ai tame " + h.typeId() + " tameable " + h.tameable() + " setOwner " + set + " setSitting " + sat
                        + " owner " + h.ownerId().map(java.util.UUID::toString).orElse("none") + " sitting " + h.sitting());
            }
        });
        commands.command("arboraistand").permission(2).executes(sender -> {
            for (EntityHandle h : tagged.get()) {
                if (h.tameable()) {
                    h.setSitting(false);
                    h.setOwner(null);
                    log.info("ai untamed " + h.typeId() + " owner " + h.ownerId().map(java.util.UUID::toString).orElse("none")
                            + " sitting " + h.sitting());
                }
            }
        });
    }

    /** Blades of the showcase windmill: spar and sail of each of the four arms at {@code turn} degrees. */
    private static void windmillBlades(dev.danielstephenson.arbor.api.Model model, float turn) {
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(turn + 90 * i);
            float c = (float) Math.cos(a);
            float s = (float) Math.sin(a);
            float deg = turn + 90 * i;
            // the spar reaches 1.7 blocks out from the hub; the sail sits beside it, towards the turning direction
            model.setPart("spar" + i, dev.danielstephenson.arbor.api.ModelPart.block("minecraft:oak_planks")
                    .at(1.75f * c, 4.2f + 1.75f * s, 1.15f).scale(3.5f, 0.18f, 0.12f).rotation(0f, 0f, deg));
            model.setPart("sail" + i, dev.danielstephenson.arbor.api.ModelPart.block("minecraft:white_wool")
                    .at(2.0f * c - 0.45f * s, 4.2f + 2.0f * s + 0.45f * c, 1.15f).scale(2.2f, 0.7f, 0.05f)
                    .rotation(0f, 0f, deg));
        }
    }

    /**
     * Display models: {@code /arbormodel <player>} stands a windmill (blocks, packets only) at the player and spins its
     * blades with interpolated transforms; proved by scripts/run-test-server.sh and the client screenshot.
     */
    private static void models(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        dev.danielstephenson.arbor.api.Model[] mill = new dev.danielstephenson.arbor.api.Model[1];
        float[] turn = {0f};
        int[] steps = {0};
        dev.danielstephenson.arbor.api.Scheduler.Task[] spinner = new dev.danielstephenson.arbor.api.Scheduler.Task[1];
        commands.command("arbormodel").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            try {
                if (mill[0] != null && !mill[0].removed()) {
                    mill[0].remove();
                }
                Location at = target.location();
                var tower = dev.danielstephenson.arbor.api.ModelPart.block("minecraft:stone_bricks");
                var b = dev.danielstephenson.arbor.api.ModelSpec.builder()
                        .part("base", tower.at(0f, 1.5f, 0f).scale(2.4f, 3f, 2.4f))
                        .part("top", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:spruce_planks")
                                .at(0f, 3.6f, 0f).scale(1.8f, 1.2f, 1.8f))
                        .part("roof", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:dark_oak_planks")
                                .at(0f, 4.4f, 0f).scale(2.2f, 0.4f, 2.2f))
                        .part("hub", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:dark_oak_log")
                                .at(0f, 4.2f, 1.0f).scale(0.5f, 0.5f, 0.5f))
                        .part("door", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:spruce_planks")
                                .at(0f, 0.9f, 1.22f).scale(0.8f, 1.8f, 0.06f))
                        .part("lamp", dev.danielstephenson.arbor.api.ModelPart.item("minecraft:lantern")
                                .at(0f, 2.2f, 1.45f).scale(0.6f));
                mill[0] = context.server().models().create(new Location(at.dimension(), Math.floor(at.x()) + 0.5,
                        at.y(), Math.floor(at.z()) + 0.5, 0f, 0f), b.build());
                mill[0].interpolation(10);
                turn[0] = 0f;
                windmillBlades(mill[0], 0f);
                if (spinner[0] != null) {
                    spinner[0].cancel();
                }
                spinner[0] = context.scheduler().runEvery(10, () -> {
                    if (mill[0] == null || mill[0].removed()) {
                        spinner[0].cancel();
                        return;
                    }
                    turn[0] = (turn[0] + 30f) % 360f;
                    windmillBlades(mill[0], turn[0]);
                    if (++steps[0] == 3) {
                        log.info("model spun 3 steps, blades at " + turn[0] + " degrees");
                    }
                });
                log.info("model made: windmill with " + mill[0].partNames().size() + " parts at " + mill[0].location());
            } catch (IllegalArgumentException | IllegalStateException e) {
                log.info("model refused: " + e.getMessage());
            }
        });
        commands.command("arbormodelmove").permission(2).argument("dx", ArgType.INTEGER).executes(sender -> {
            Location at = mill[0].location();
            mill[0].moveTo(new Location(at.dimension(), at.x() + sender.args().integer("dx"), at.y(), at.z(), at.yaw(), 0f));
            log.info("model moved by " + sender.args().integer("dx"));
        });
        commands.command("arbormodelturn").permission(2).argument("yaw", ArgType.INTEGER).executes(sender -> {
            mill[0].rotate(sender.args().integer("yaw"));
            log.info("model turned to " + mill[0].location().yaw());
        });
        commands.command("arbormodelbad").permission(2).executes(sender -> {
            var models = context.server().models();
            Location here = mill[0].location();
            var ok = dev.danielstephenson.arbor.api.ModelSpec.builder()
                    .part("a", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:stone")).build();
            Runnable[] bad = {
                    () -> models.create(new Location(here.dimension(), Double.NaN, 0, 0, 0f, 0f), ok),
                    () -> models.create(new Location("minecraft:nowhere", 0, 0, 0, 0f, 0f), ok),
                    () -> models.create(here, null),
                    () -> models.create(here, dev.danielstephenson.arbor.api.ModelSpec.builder()
                            .part("a", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:not_a_block")).build()),
                    () -> models.create(here, dev.danielstephenson.arbor.api.ModelSpec.builder()
                            .part("a", dev.danielstephenson.arbor.api.ModelPart.item("minecraft:not_an_item")).build()),
                    () -> mill[0].interpolation(-1),
                    () -> mill[0].moveTo(new Location("minecraft:the_nether", 0, 0, 0, 0f, 0f)),
                    () -> mill[0].setPart("Bad Name", dev.danielstephenson.arbor.api.ModelPart.block("minecraft:stone"))};
            int refused = 0;
            for (Runnable r : bad) {
                try {
                    r.run();
                } catch (IllegalArgumentException e) {
                    refused++;
                }
            }
            log.info("model bad input refused " + refused + " of " + bad.length);
            int made = models.list().size();
            try {
                while (true) {
                    models.create(here, ok);
                    made++;
                }
            } catch (IllegalStateException e) {
                log.info("model cap reached at " + made);
            }
            for (var m : models.list()) {
                if (m != mill[0]) {
                    m.remove();
                }
            }
            log.info("model extras removed, " + models.list().size() + " left");
        });
        commands.command("arbormodeloff").permission(2).executes(sender -> {
            mill[0].remove();
            log.info("model removed: " + mill[0].removed());
        });
    }

    /** Round 4 hooks: world saves, advancements, server stats, the empty server. {@code /arborstats} prints the stats. */
    private static void serverFacts(ModContext context) {
        ModLogger log = context.logger();
        Events events = context.events();
        events.onWorldSaved(e -> log.info("world saved (shutdown: " + e.shutdown() + ")"));
        events.onAdvancement(e -> log.info(e.player().name() + " earned advancement " + e.advancementId()
                + " (title \"" + e.title() + "\")"));
        events.onServerEmpty(server -> log.info("server empty (online: " + server.playersOnline() + ")"));
        context.commands().command("arborstats").executes(sender -> {
            ServerStats st = context.server().stats();
            log.info(String.format(Locale.ROOT, "stats: tps %.2f, mspt %.2f, players %d/%d, uptime %d s",
                    st.tps(), st.mspt(), st.playersOnline(), st.playersMax(), st.uptimeSeconds()));
        });
    }

    /** Per-player sidebar: {@code /arborpside <player> <text>} and {@code /arborpsideoff <player>}. */
    private static void playerSidebars(ModContext context) {
        ModLogger log = context.logger();
        Commands commands = context.commands();
        commands.command("arborpside").permission(2).argument("target", ArgType.PLAYER)
                .argument("text", ArgType.TEXT).executes(sender -> {
                    Player target = sender.args().player("target");
                    String text = sender.args().string("text");
                    target.sidebar().title("For " + target.name()).lines("only " + target.name(), text);
                    log.info("player sidebar for " + target.name() + " set with line \"" + text + "\"");
                });
        commands.command("arborpsideoff").permission(2).argument("target", ArgType.PLAYER).executes(sender -> {
            Player target = sender.args().player("target");
            target.sidebar().clear();
            log.info("player sidebar for " + target.name() + " cleared");
        });
    }

    /** {@code dimension|x|y|z|yaw|pitch}, numbers with a dot (Locale.ROOT). */
    static String encode(Location l) {
        return String.join("|", l.dimension(), num(l.x()), num(l.y()), num(l.z()), num(l.yaw()), num(l.pitch()));
    }

    static Optional<Location> decode(String s) {
        String[] f = s.split("\\|");
        if (f.length != 6) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Location(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                    Double.parseDouble(f[3]), Float.parseFloat(f[4]), Float.parseFloat(f[5])));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static String num(double d) {
        return String.format(Locale.ROOT, "%s", d);
    }

    /** The /hello-ui screen: a label, a text field and two buttons. Labels have no id, so a new label means a new tree. */
    private static UiScreen helloScreen(String status) {
        return UiScreen.builder("Hello from the server").root(Ui.column(
                Ui.label(status),
                Ui.textField("name", "Your name", "").width(180),
                Ui.row(Ui.button("hello", "Say hello").width(86), Ui.button("close", "Close").width(86)))).build();
    }

    private static ScreenEvents helloEvents(ModLogger log) {
        int[] greeted = {0};
        return new ScreenEvents() {
            @Override public void onSubmit(ScreenSession screen, String buttonId, Map<String, String> fields) {
                if (buttonId.equals("close")) {
                    screen.close();
                    log.info("ui-server: close by " + screen.player().name());
                    return;
                }
                String name = fields.getOrDefault("name", "").strip();
                String who = name.isEmpty() ? screen.player().name() : name;
                log.info("ui-server: click " + buttonId + " name=" + name + " by " + screen.player().name());
                screen.player().sendMessage("Hello, " + who + "! (from the server screen)");
                greeted[0]++;
                screen.replace(helloScreen("Said hello " + greeted[0] + " time(s), last to " + who + "."));
            }

            @Override public void onClick(ScreenSession screen, String buttonId) {
                onSubmit(screen, buttonId, Map.of());
            }

            @Override public void onClose(ScreenSession screen) {
                log.info("ui-server: screen closed by the player " + screen.player().name());
            }
        };
    }

    private static void cmdTest(ModLogger log, dev.danielstephenson.arbor.api.CommandSender sender, String what) {
        log.info("cmd test: " + what);
        sender.reply("cmd test: " + what);
    }

    private static Box parseBox(String text) {
        if (text.isBlank()) {
            return null;
        }
        String[] p = text.split(",");
        if (p.length != 6) {
            throw new IllegalArgumentException("protect-box needs x1,y1,z1,x2,y2,z2: " + text);
        }
        int[] n = new int[6];
        for (int k = 0; k < 6; k++) {
            n[k] = Integer.parseInt(p[k].trim());
        }
        return Box.of(n[0], n[1], n[2], n[3], n[4], n[5]);
    }

    private static BlockPos shift(BlockPos b, String direction) {
        return switch (direction) {
            case "up" -> new BlockPos(b.x(), b.y() + 1, b.z());
            case "down" -> new BlockPos(b.x(), b.y() - 1, b.z());
            case "north" -> new BlockPos(b.x(), b.y(), b.z() - 1);
            case "south" -> new BlockPos(b.x(), b.y(), b.z() + 1);
            case "east" -> new BlockPos(b.x() + 1, b.y(), b.z());
            default -> new BlockPos(b.x() - 1, b.y(), b.z());
        };
    }
}
