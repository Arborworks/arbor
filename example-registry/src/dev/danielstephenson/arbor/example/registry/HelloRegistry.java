package dev.danielstephenson.arbor.example.registry;

import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.BlockHandle;
import dev.danielstephenson.arbor.api.BlockSpec;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Side;
import java.util.Optional;

/**
 * The example registry mod (design A1, docs/design-registries.md): one item that is really in the game's
 * item registry, so {@code /give @p hello-registry:gem} works. The same jar goes into the mods folder of
 * the server and of every client that joins it (the game does not synchronize item registries).
 */
public final class HelloRegistry implements ArborMod {
    @Override public String id() { return "hello-registry"; }

    @Override public void onLoad(ModContext context) {
        // A registered item. The stand-in is what it is saved as when the mod is removed (see the docs).
        ItemHandle gem = context.content().registerItem("hello-registry:gem",
                ItemSpec.stand("minecraft:amethyst_shard").name("Hello gem").maxStack(32));
        // A registered block (EXPERIMENTAL): one state, a block item with the same id. See docs/registries-phase0.md.
        BlockHandle marble = context.content().registerBlock("hello-registry:marble",
                BlockSpec.stone().name("Hello marble").strength(2f, 6f));
        context.logger().info("registering " + marble.id() + " on the " + context.side());
        context.logger().info("registering " + gem.id() + " on the " + context.side());
        if (context.side() == Side.SERVER) {
            context.commands().command("gem").optionalArgument("target", ArgType.PLAYER).executes(sender -> {
                Optional<Player> target = sender.args().has("target")
                        ? Optional.of(sender.args().player("target")) : sender.player();
                sender.reply(target.isPresent() && gem.give(target.get(), 1)
                        ? "Gave a gem to " + target.get().name() : "Could not give the gem.");
            });
        }
    }
}
