package dev.danielstephenson.arbor.testmods.vblockdemo;

import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.CommandSender;
import dev.danielstephenson.arbor.api.Content;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.VirtualBlock;
import dev.danielstephenson.arbor.api.VirtualBlockSpec;

/**
 * Test mod for virtual blocks (scripts/run-test-vblocks.sh): a crate (emerald block) that a player places from its
 * item, that says "crate used" when clicked, and a "spinner" (a crafter stand-in whose placed orientation follows the
 * player's yaw). Every action prints a "VB ..." proof line.
 */
public final class VBlockDemoMod implements ArborMod {
    private ModContext ctx;
    private ItemHandle crateItem;
    private ItemHandle spinnerItem;
    private VirtualBlock crate;
    private VirtualBlock spinner;

    @Override
    public String id() {
        return "vblock-demo";
    }

    @Override
    public void onLoad(ModContext context) {
        ctx = context;
        Content c = context.content();
        crateItem = c.item("vblock-demo:crate", ItemSpec.stand("minecraft:emerald_block").name("Demo Crate"));
        spinnerItem = c.item("vblock-demo:spinner", ItemSpec.stand("minecraft:crafter").name("Demo Spinner"));
        crate = c.virtualBlock("vblock-demo:crate", VirtualBlockSpec.stand("minecraft:emerald_block").name("Demo Crate").item("vblock-demo:crate"))
                .onUse(ev -> {
                    context.logger().info("VB use crate at " + ev.dimension() + " " + ev.pos() + " " + ev.handType());
                    ev.cancel();
                });
        spinner = c.virtualBlock("vblock-demo:spinner", VirtualBlockSpec.stand("minecraft:crafter").name("Demo Spinner")
                        .item("vblock-demo:spinner").dropInCreative(true).ignoring("triggered", "crafting"))
                .onPlace(ev -> {
                    String dir = ev.yaw() < 45 || ev.yaw() >= 315 ? "south" : ev.yaw() < 135 ? "west" : ev.yaw() < 225 ? "north" : "east";
                    context.logger().info("VB place spinner facing " + dir);
                    return "minecraft:crafter[orientation=" + dir + "_up]";
                })
                .onStale(r -> context.logger().info("VB stale " + r.id() + " " + r.x() + " " + r.y() + " " + r.z()));
        context.commands().command("vbtest").optionalArgument("sub", ArgType.WORD).optionalArgument("a", ArgType.WORD)
                .optionalArgument("b", ArgType.WORD).optionalArgument("c", ArgType.WORD).executes(this::run);
        context.logger().info("loaded: virtual blocks " + crate.id() + ", " + spinner.id());
    }

    private Location at(CommandSender s, int first) {
        String[] n = {"a", "b", "c"};
        int[] v = new int[3];
        for (int i = 0; i < 3; i++) {
            v[i] = Integer.parseInt(s.args().string(n[i]));
        }
        return new Location(Location.OVERWORLD, v[0] + 0.5, v[1] + 0.5, v[2] + 0.5, 0f, 0f);
    }

    private void run(CommandSender s) {
        String sub = s.args().has("sub") ? s.args().string("sub") : "";
        switch (sub) {
            case "give" -> {
                crateItem.give(s.player().orElseThrow(), 4);
                spinnerItem.give(s.player().orElseThrow(), 4);
                s.reply("given");
            }
            case "place" -> s.reply("VB place " + crate.place(at(s, 0), null, false));
            case "at" -> {
                var r = ctx.content().virtualBlockAt(at(s, 0));
                s.reply("VB at " + r.map(x -> x.id() + " " + x.state()).orElse("none"));
            }
            case "count" -> s.reply("VB count " + ctx.content().virtualBlockRecords().size());
            case "container" -> s.reply("VB container " + ctx.server().isContainer(at(s, 0)));
            case "state" -> s.reply("VB state " + ctx.server().blockState(at(s, 0)).orElse("unloaded"));
            case "set" -> s.reply("VB set " + ctx.server().setBlockState(at(s, 0), "minecraft:chest[facing=north]", true));
            default -> s.reply("vbtest give | place x y z | at x y z | count | container x y z | state x y z | set x y z");
        }
    }
}
