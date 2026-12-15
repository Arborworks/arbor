package dev.danielstephenson.arbor.example;

import dev.danielstephenson.arbor.api.EntityHandle;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Server;
import dev.danielstephenson.arbor.api.Vec3;
import java.util.Optional;
import java.util.UUID;

/**
 * Proofs of the world-mutating server APIs (blocks, chunks, containers, item entities), run by
 * scripts/run-test-world-api.sh on a real server with /arborworldapi. One log line per assertion:
 * "WORLDAPI PASS name" or "WORLDAPI FAIL name: detail", then "WORLDAPI DONE pass=N fail=M". The test area is
 * x/z 600..620 of the flat overworld (the script force-loads it); the first phase runs in one tick, the
 * entity phases wait for game ticks.
 */
final class WorldApiProof {
    private static final String OW = "minecraft:overworld";
    private final ModContext context;
    private final ModLogger log;
    private final Server server;
    private int pass;
    private int fail;

    private WorldApiProof(ModContext context) {
        this.context = context;
        this.log = context.logger();
        this.server = context.server();
    }

    static void register(ModContext context) {
        context.commands().command("arborworldapi").permission(2).executes(sender -> {
            WorldApiProof proof = new WorldApiProof(context);
            try {
                proof.blocks();
                proof.chunks();
                proof.containers();
                proof.entities();
            } catch (Throwable t) {
                proof.check("unexpected exception " + t, false, t.toString());
                proof.finish();
            }
        });
    }

    private static Location at(double x, double y, double z) {
        return new Location(OW, x, y, z, 0f, 0f);
    }

    private void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            log.info("WORLDAPI PASS " + name);
        } else {
            fail++;
            log.info("WORLDAPI FAIL " + name + ": " + detail);
        }
    }

    private void finish() {
        log.info("WORLDAPI DONE pass=" + pass + " fail=" + fail);
    }

    private String state(Location l) {
        return server.blockState(l).orElse("<none>");
    }

    private void blocks() {
        Location p = at(600, -60, 600);
        server.setBlockState(p, "minecraft:air", false);
        check("setBlockState onlyIfReplaceable=true into air", server.setBlockState(p, "minecraft:oak_planks", true), "refused");
        check("blockState reads planks back", state(p).equals("minecraft:oak_planks"), state(p));
        check("setBlockState onlyIfReplaceable=true refuses an occupied block",
                !server.setBlockState(p, "minecraft:dirt", true) && state(p).equals("minecraft:oak_planks"), state(p));
        check("setBlockState onlyIfReplaceable=false replaces it", server.setBlockState(p, "minecraft:stone", false), "refused");
        check("blockState reads stone back", state(p).equals("minecraft:stone"), state(p));
        Location st = at(602, -60, 600);
        server.setBlockState(st, "minecraft:air", false);
        check("setBlockState with properties", server.setBlockState(st, "minecraft:oak_stairs[facing=east,half=top]", false), "refused");
        check("blockState reads the properties back",
                state(st).startsWith("minecraft:oak_stairs[") && state(st).contains("facing=east") && state(st).contains("half=top"), state(st));
        Location air = at(604, -50, 600);
        server.setBlockState(air, "minecraft:air", false);
        check("onlyIfReplaceable=true refuses a state that cannot survive (button in mid air)",
                !server.setBlockState(air, "minecraft:crimson_button[face=floor]", true) && state(air).equals("minecraft:air"), state(air));
        check("unknown state is refused", !server.setBlockState(at(606, -60, 600), "minecraft:not_a_block", false), "accepted");
        check("unknown dimension is refused", !server.setBlockState(new Location("minecraft:nowhere", 0, 0, 0, 0f, 0f), "minecraft:stone", false), "accepted");
        // The script also reads the stone back with a vanilla `execute if block 600 -60 600 minecraft:stone`.
    }

    private void chunks() {
        Location loaded = at(600, -60, 600);
        Location far = at(1_000_000, -60, 1_000_000);
        check("isLoaded true for a force-loaded chunk", server.isLoaded(loaded), "false");
        check("isLoaded false for a far chunk", !server.isLoaded(far), "true");
        check("blockState empty in an unloaded chunk", server.blockState(far).isEmpty(), server.blockState(far).orElse(""));
        check("setBlockState refused in an unloaded chunk", !server.setBlockState(far, "minecraft:stone", false), "accepted");
        check("entitiesInBox empty in an unloaded chunk",
                server.entitiesInBox(OW, 999_999, -64, 999_999, 1_000_001, 0, 1_000_001).isEmpty(), "found some");
        // The same question again: the calls above must not have loaded it.
        check("isLoaded still false after those calls (nothing loaded it)", !server.isLoaded(far), "true");
        log.info("WORLDAPI the script checks with vanilla forceload query that the far chunk stayed unloaded");
    }

    private void containers() {
        ItemHandle ruby = context.content().item("hello-arbor:proof-ruby", ItemSpec.stand("minecraft:emerald").name("Proof Ruby"));
        Location a = at(610, -60, 600);
        Location b = at(612, -60, 600);
        Location stone = at(600, -60, 600);
        Location furnace = at(614, -60, 600);
        for (Location l : new Location[] {a, b, furnace}) {
            server.setBlockState(l, "minecraft:air", false);
        }
        check("chest A placed", server.setBlockState(a, "minecraft:chest", true), "refused");
        check("chest B placed", server.setBlockState(b, "minecraft:chest", true), "refused");
        check("furnace placed", server.setBlockState(furnace, "minecraft:furnace", true), "refused");
        check("isContainer true for chest and furnace", server.isContainer(a) && server.isContainer(furnace), "false");
        check("isContainer false for stone and air", !server.isContainer(stone) && !server.isContainer(at(616, -60, 600)), "true");

        Location aboveA = at(610.5, -58, 600.5);
        Location aboveB = at(612.5, -58, 600.5);
        Optional<EntityHandle> dropped = ruby.drop(aboveA, 5);
        check("ItemHandle.drop spawns an item entity", dropped.isPresent(), "empty");
        if (dropped.isEmpty()) {
            return;
        }
        EntityHandle first = dropped.get();
        check("dropped item entity is a named virtual item x5",
                first.itemStack().map(v -> v.count() == 5 && v.arborId().filter("hello-arbor:proof-ruby"::equals).isPresent()).orElse(false),
                String.valueOf(first.itemStack()));
        int moved = server.insertItem(first, a, "up", 2);
        check("insertItem honours max (2 of 5 moved)", moved == 2, "moved " + moved);
        check("entity keeps the rest (3 left, still alive)",
                first.alive() && first.itemStack().map(v -> v.count() == 3).orElse(false), String.valueOf(first.itemStack()));
        moved = server.insertItem(first, a, "up", 64);
        check("insertItem moves the rest (3)", moved == 3, "moved " + moved);
        check("entity is removed when nothing is left", !first.alive(), "alive");

        Optional<EntityHandle> taken = server.takeItem(a, "up", 3, aboveB);
        check("takeItem returns an item entity", taken.isPresent(), "empty");
        taken.ifPresent(t -> {
            check("takeItem keeps the components (still hello-arbor:proof-ruby, x3)",
                    t.itemStack().map(v -> v.id().equals("minecraft:emerald") && v.count() == 3
                            && v.arborId().filter("hello-arbor:proof-ruby"::equals).isPresent()).orElse(false), String.valueOf(t.itemStack()));
            int into = server.insertItem(t, b, "up", 64);
            check("insertItem into chest B (3)", into == 3, "moved " + into);
        });
        Optional<EntityHandle> rest = server.takeItem(a, "up", 64, aboveA);
        check("chest A still holds the other 2", rest.flatMap(EntityHandle::itemStack).map(v -> v.count() == 2).orElse(false),
                String.valueOf(rest.flatMap(EntityHandle::itemStack)));
        rest.ifPresent(EntityHandle::remove);
        check("takeItem from the now empty chest A gives nothing", server.takeItem(a, "up", 64, aboveA).isEmpty(), "got an item");
        Optional<EntityHandle> fromB = server.takeItem(b, "up", 1, aboveB);
        check("chest B holds its own named item", fromB.flatMap(EntityHandle::itemStack)
                .map(v -> v.count() == 1 && v.arborId().isPresent()).orElse(false), String.valueOf(fromB.flatMap(EntityHandle::itemStack)));
        fromB.ifPresent(EntityHandle::remove);

        // Hopper slot rules: a furnace takes smeltable input from above, only fuel from the sides.
        ItemHandle dirtItem = context.content().item("hello-arbor:proof-dirt", ItemSpec.stand("minecraft:dirt").name("Proof Dirt"));
        ItemHandle coalItem = context.content().item("hello-arbor:proof-coal", ItemSpec.stand("minecraft:coal").name("Proof Coal"));
        EntityHandle d = dirtItem.drop(aboveA, 1).orElse(null);
        EntityHandle c = coalItem.drop(aboveA, 2).orElse(null);
        check("furnace test items dropped", d != null && c != null, "null");
        if (d != null && c != null) {
            check("furnace side refuses a non-fuel (dirt)", server.insertItem(d, furnace, "north", 64) == 0, "moved");
            check("furnace side takes fuel (coal x2)", server.insertItem(c, furnace, "north", 64) == 2, "refused");
            check("furnace top takes input (dirt)", server.insertItem(d, furnace, "up", 64) == 1, "refused");
            d.remove();
            c.remove();
        }
        EntityHandle s = dirtItem.drop(aboveA, 1).orElse(null);
        check("insertItem into a non-container moves nothing", s != null && server.insertItem(s, stone, "up", 64) == 0, "moved");
        check("takeItem from a non-container is empty", server.takeItem(stone, "up", 1, aboveA).isEmpty(), "got an item");
        if (s != null) {
            s.remove();
        }
    }

    private void entities() {
        ItemHandle ruby = context.content().item("hello-arbor:proof-ruby", ItemSpec.stand("minecraft:emerald").name("Proof Ruby"));
        Location start = at(620.5, -50, 600.5);
        Optional<EntityHandle> dropped = ruby.drop(start, 1);
        check("entity phase: item dropped in mid air", dropped.isPresent(), "empty");
        if (dropped.isEmpty()) {
            finish();
            return;
        }
        EntityHandle item = dropped.get();
        UUID id = item.uuid();
        boolean found = server.entitiesInBox(OW, 619, -52, 599, 622, -48, 602).stream().anyMatch(e -> e.uuid().equals(id));
        check("entitiesInBox finds the item entity", found, "not found");
        check("entitiesInBox does not find it in a box elsewhere",
                server.entitiesInBox(OW, 700, -52, 599, 703, -48, 602).stream().noneMatch(e -> e.uuid().equals(id)), "found");
        check("entitiesInBox reports it as minecraft:item",
                server.entitiesInBox(OW, 619, -52, 599, 622, -48, 602).stream().filter(e -> e.uuid().equals(id))
                        .allMatch(e -> e.typeId().equals("minecraft:item")), "other type");
        check("onGround false in mid air", !item.onGround(), "true");
        check("extendItemLifetime true for an item entity", item.extendItemLifetime(), "false");
        Optional<EntityHandle> pig = server.spawn("minecraft:pig", at(630.5, -60, 600.5));
        check("extendItemLifetime false for a pig", pig.map(p -> !p.extendItemLifetime()).orElse(false), "true or no pig");

        item.setVelocity(new Vec3(0.4, 0.2, 0));
        Vec3 v = item.velocity();
        check("velocity reads back what setVelocity set", Math.abs(v.x() - 0.4) < 1e-6 && Math.abs(v.y() - 0.2) < 1e-6 && Math.abs(v.z()) < 1e-6, v.toString());
        double x0 = item.location().x();
        int age0 = item.ageTicks();
        context.scheduler().runLater(10, () -> {
            try {
                check("the item entity moved along the velocity (x grew by over 0.5)", item.location().x() - x0 > 0.5,
                        "x " + x0 + " -> " + item.location().x());
                check("ageTicks grows", item.ageTicks() > age0, age0 + " -> " + item.ageTicks());
            } catch (Throwable t) {
                check("velocity phase exception", false, t.toString());
            }
        });
        context.scheduler().runLater(140, () -> {
            try {
                check("onGround true after the fall", item.onGround(), "false at " + item.location());
                item.remove();
                check("remove: entity no longer alive", !item.alive(), "alive");
                check("remove: entitiesInBox no longer lists it",
                        server.entitiesInBox(OW, 600, -64, 590, 700, 0, 610).stream().noneMatch(e -> e.uuid().equals(id)), "listed");
                check("remove: lookup by uuid is empty", server.entity(id).isEmpty(), "found");
                pig.ifPresent(EntityHandle::remove);
            } catch (Throwable t) {
                check("ground phase exception", false, t.toString());
            }
            finish();
        });
    }
}
