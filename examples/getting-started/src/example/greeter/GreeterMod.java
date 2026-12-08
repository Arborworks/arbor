package example.greeter;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.Side;

/** The tutorial mod (docs/getting-started.md): one jar, server and client parts chosen by {@code side()}. */
public final class GreeterMod implements ArborMod {
    @Override
    public String id() {
        return "greeter";
    }

    @Override
    public void onLoad(ModContext context) {
        String greeting = context.config().get("greeting", "Welcome");
        context.logger().info("loaded on the " + context.side() + " (greeting \"" + greeting + "\")");

        if (context.side() == Side.SERVER) {
            // A listener: runs for every player who joins.
            context.events().onPlayerJoin(player -> player.sendMessage(greeting + ", " + player.name() + "!"));

            // A command: /greet and /greet <name>.
            context.commands().command("greet").optionalArgument("name", ArgType.WORD).executes(sender -> {
                String who = sender.args().has("name") ? sender.args().string("name") : sender.name();
                sender.reply(greeting + ", " + who + "!");
            });
        } else {
            // Client part: one line of text on the HUD, and a chat line when you join a world.
            context.clientEvents().onHudText(hud -> hud.text("Greeter is loaded", 4, 4, 0xFFFFFF));
            context.clientEvents().onJoinWorld(client -> client.showMessage(greeting + " from the Greeter client mod"));
        }
    }
}
