package dev.danielstephenson.arbor.testmods.consumer;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ModContext;

import dev.danielstephenson.arbor.testmods.provider.Greeter;

/** Calls the provider's service and reads the provider's metadata. */
public final class ConsumerMod implements ArborMod {
    @Override public String id() { return "svc-consumer"; }

    @Override public void onLoad(ModContext context) {
        Greeter greeter = context.services().lookup(Greeter.class).orElseThrow();
        context.logger().info("service says: " + greeter.greet("consumer"));
        context.modInfo("svc-provider").ifPresent(m -> context.logger().info(
                "provider is " + m.name() + " " + m.version() + " by " + m.authors()));
        context.logger().info("loaded after the provider: " + context.loadedMods()
                + ", arbor " + context.arborVersion());
    }
}
