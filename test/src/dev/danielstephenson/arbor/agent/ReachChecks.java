package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.BlockPos;
import dev.danielstephenson.arbor.api.Box;
import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.PlayerMove;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Offline checks of the server-reach pieces that do not need the game: the block interaction event
 * (stand-ins with the 26.3 method names), the throttled move check, the area helpers built on it, and
 * the sidebar line names. Boss bars and the sidebar objective drive game classes and are proven on a
 * real server by scripts/run-test-server.sh.
 */
final class ReachChecks {
    private ReachChecks() {}

    /** ServerPlayer stand-in whose position the test changes. */
    public static final class Walker {
        private final String name;
        private final UUID id;
        double x;
        double y = -60;
        double z = 7;
        String dimension = "minecraft:overworld";

        Walker(String name, long id) {
            this.name = name;
            this.id = new UUID(7, id);
        }

        public String getPlainTextName() { return name; }
        public UUID getUUID() { return id; }
        public double getX() { return x; }
        public double getY() { return y; }
        public double getZ() { return z; }
        public float getYRot() { return 0; }
        public float getXRot() { return 0; }
        public Lvl level() { return new Lvl(dimension); }
        public Object getItemInHand(Hand hand) { return new EmptyStack(); }
    }

    /** ItemStack stand-in: an empty stack. */
    public static final class EmptyStack {
        public boolean isEmpty() { return true; }
    }

    /** Level stand-in: dimension() and, for blocks, getBlockState(pos).getBlock(). */
    public static final class Lvl {
        private final String dimension;

        Lvl(String dimension) {
            this.dimension = dimension;
        }

        public Lvl dimension() { return this; }
        public String identifier() { return dimension; }
        public Lvl getBlockState(Object pos) { return this; }
        public Object getBlock() { return this; }
    }

    /** BlockPos stand-in (also a mutable one: the fields can change after the hook). */
    public static final class Pos {
        int x, y, z;
        Pos(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public int getX() { return x; }
        public int getY() { return y; }
        public int getZ() { return z; }
    }

    /** Vec3, Direction, ServerExplosion and PistonStructureResolver stand-ins for the world protection events. */
    public static final class Vec { public double x() { return 5.5; } public double y() { return 64; } public double z() { return -2.5; } }
    public static final class Dir { public String getName() { return "east"; } }
    public static final class Blast {
        public Lvl level() { return new Lvl("minecraft:overworld"); }
        public Vec center() { return new Vec(); }
        public float radius() { return 4f; }
        public Object getDirectSourceEntity() { return null; }
    }
    public static final class Resolver {
        final Dir dir;
        Resolver(Dir dir) { this.dir = dir; }
        public Dir getPushDirection() { return dir; }
        public List<Object> getToPush() { return List.of(new Pos(1, 2, 3), new Pos(2, 2, 3)); }
        public List<Object> getToDestroy() { return List.of(new Pos(3, 2, 3)); }
    }

    /** MinecraftServer stand-in: getPlayerList().getPlayers(). */
    public static final class Srv {
        final List<Object> players = new ArrayList<>();

        public Srv getPlayerList() { return this; }
        public List<Object> getPlayers() { return players; }
    }

    /** MenuProvider (a block entity) and AbstractContainerMenu stand-in: getDisplayName().getString(), getBlockPos(), getType(). */
    public static final class Prov {
        private final String title;

        Prov(String title) {
            this.title = title;
        }

        public Prov getDisplayName() { return this; }
        public String getString() { return title; }
        public DispatchSmokeTest.FakeBlockPos getBlockPos() { return new DispatchSmokeTest.FakeBlockPos(-60); }
        public Object getType() { return this; }
    }

    /** InteractionHand stand-in: name(). */
    public enum Hand { MAIN_HAND, OFF_HAND }

    /** Holograms: argument checks, billboard names and the 0.8.0 default of the API. */
    static void hologramChecks() {
        var here = new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 1, 2, 3, 0f, 0f);
        GameHolograms.checkLocation(here);
        for (dev.danielstephenson.arbor.api.Location bad : new dev.danielstephenson.arbor.api.Location[] {
                null, new dev.danielstephenson.arbor.api.Location(null, 0, 0, 0, 0f, 0f),
                new dev.danielstephenson.arbor.api.Location("minecraft:overworld", Double.NaN, 0, 0, 0f, 0f),
                new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 0, Double.POSITIVE_INFINITY, 0, 0f, 0f),
                new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 0, 0, 0, Float.NaN, 0f),
                new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 4.0e7, 0, 0, 0f, 0f)}) {
            boolean threw = false;
            try {
                GameHolograms.checkLocation(bad);
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "a bad hologram location is refused: " + bad);
        }
        GameHolograms.checkText(dev.danielstephenson.arbor.api.Text.literal("a".repeat(GameHolograms.MAX_TEXT)));
        for (dev.danielstephenson.arbor.api.Text bad : new dev.danielstephenson.arbor.api.Text[] {
                null, dev.danielstephenson.arbor.api.Text.literal(""),
                dev.danielstephenson.arbor.api.Text.literal("a".repeat(GameHolograms.MAX_TEXT + 1))}) {
            boolean threw = false;
            try {
                GameHolograms.checkText(bad);
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "bad hologram text is refused");
        }
        for (float bad : new float[] {0f, -1f, Float.NaN, GameHolograms.MAX_SCALE + 1f}) {
            boolean threw = false;
            try {
                GameHolograms.checkScale(bad);
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "bad hologram scale is refused: " + bad);
        }
        GameHolograms.checkScale(GameHolograms.MAX_SCALE);
        check(GameHolograms.billboardName("Center").equals("CENTER") && GameHolograms.billboardName("fixed").equals("FIXED"),
                "billboard names map to the game's constants");
        boolean threw = false;
        try {
            GameHolograms.billboardName("sideways");
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        check(threw, "an unknown billboard word is refused");
        check(GameHolograms.LEAVE_BLOCKS > dev.danielstephenson.arbor.api.Holograms.SEE_BLOCKS, "leaving needs more distance than entering (no flicker)");
        dev.danielstephenson.arbor.api.Server bare = (dev.danielstephenson.arbor.api.Server) java.lang.reflect.Proxy.newProxyInstance(
                ReachChecks.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Server.class},
                (proxy, method, args) -> method.isDefault()
                        ? java.lang.invoke.MethodHandles.privateLookupIn(dev.danielstephenson.arbor.api.Server.class,
                                java.lang.invoke.MethodHandles.lookup()).unreflectSpecial(method, dev.danielstephenson.arbor.api.Server.class)
                                .bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args)
                        : null);
        try {
            bare.holograms();
            check(false, "the default holograms() throws");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("needs Arbor 0.8.0 or later"), "the default holograms() names the version: " + e.getMessage());
        }
        GameHolograms none = new GameHolograms(() -> null);
        try {
            none.forMod("m").create(here, "x");
            check(false, "creating before the server started throws");
        } catch (IllegalStateException e) {
            check(none.size() == 0, "a refused hologram is not kept");
        }
    }

    /** Effects: argument checks and the 0.8.0 default of the API. */
    static void effectChecks() {
        var chan = dev.danielstephenson.arbor.api.Effects.Channel.PLAYERS;
        GameEffects.checkLocation(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 1, 2, 3, 0f, 0f));
        GameEffects.checkSound("minecraft:block.anvil.land", chan, 1f, 1f);
        GameEffects.checkSound("arbor:custom.ding", chan, 0f, 2f);
        GameEffects.checkParticles("flame", GameEffects.MAX_PARTICLES, 0, 0, 0, 0);
        check(GameEffects.checkId("flame", "x").equals("minecraft:flame"), "an id without a namespace is minecraft:");
        for (String bad : new String[] {null, "", "Not A Sound", "a:b:c", "UPPER:case", "x y"}) {
            boolean threw = false;
            try {
                GameEffects.checkId(bad, "an id");
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "a bad id is refused: " + bad);
        }
        Runnable[] bad = {
                () -> GameEffects.checkLocation(null),
                () -> GameEffects.checkLocation(new dev.danielstephenson.arbor.api.Location(null, 0, 0, 0, 0f, 0f)),
                () -> GameEffects.checkLocation(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", Double.NaN, 0, 0, 0f, 0f)),
                () -> GameEffects.checkLocation(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 4.0e7, 0, 0, 0f, 0f)),
                () -> GameEffects.checkSound("minecraft:a", null, 1f, 1f),
                () -> GameEffects.checkSound("minecraft:a", chan, -1f, 1f),
                () -> GameEffects.checkSound("minecraft:a", chan, Float.NaN, 1f),
                () -> GameEffects.checkSound("minecraft:a", chan, GameEffects.MAX_VOLUME + 1f, 1f),
                () -> GameEffects.checkSound("minecraft:a", chan, 1f, 0.4f),
                () -> GameEffects.checkSound("minecraft:a", chan, 1f, 2.1f),
                () -> GameEffects.checkParticles("flame", 0, 0, 0, 0, 0),
                () -> GameEffects.checkParticles("flame", GameEffects.MAX_PARTICLES + 1, 0, 0, 0, 0),
                () -> GameEffects.checkParticles("flame", 1, -1, 0, 0, 0),
                () -> GameEffects.checkParticles("flame", 1, 0, Double.NaN, 0, 0),
                () -> GameEffects.checkParticles("flame", 1, 0, 0, GameEffects.MAX_SPREAD + 1, 0),
                () -> GameEffects.checkParticles("flame", 1, 0, 0, 0, GameEffects.MAX_SPEED + 1)};
        for (int i = 0; i < bad.length; i++) {
            boolean threw = false;
            try {
                bad[i].run();
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, "bad effect input " + i + " is refused");
        }
        dev.danielstephenson.arbor.api.Server bare = (dev.danielstephenson.arbor.api.Server) java.lang.reflect.Proxy.newProxyInstance(
                ReachChecks.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Server.class},
                (proxy, method, args) -> java.lang.invoke.MethodHandles.privateLookupIn(dev.danielstephenson.arbor.api.Server.class,
                        java.lang.invoke.MethodHandles.lookup()).unreflectSpecial(method, dev.danielstephenson.arbor.api.Server.class)
                        .bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args));
        try {
            bare.effects();
            check(false, "the default effects() throws");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("needs Arbor 0.8.0 or later"), "the default effects() names the version: " + e.getMessage());
        }
        try {
            new GameEffects(() -> null).playSound(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 0, 0, 0, 0f, 0f),
                    "minecraft:block.anvil.land", 1f, 1f);
            check(false, "playing before the server started throws");
        } catch (IllegalStateException expected) {
            // refused: nothing to send to
        }
    }

    /** Display models: part and spec checks, the transformation maths and the 0.8.0 default of the API. */
    static void modelChecks() {
        var block = dev.danielstephenson.arbor.api.ModelPart.block("minecraft:oak_log[axis=x]");
        check(block.sx() == 1f && block.context().equals("fixed"), "a part starts at scale 1, offset 0");
        for (java.util.function.Supplier<Object> bad : java.util.List.<java.util.function.Supplier<Object>>of(
                () -> dev.danielstephenson.arbor.api.ModelPart.block("Not A Block!"),
                () -> dev.danielstephenson.arbor.api.ModelPart.block(null),
                () -> block.scale(0f),
                () -> block.scale(1f, -1f, 1f),
                () -> block.scale(dev.danielstephenson.arbor.api.ModelPart.MAX_SCALE + 1f),
                () -> block.at(Float.NaN, 0f, 0f),
                () -> block.at(0f, dev.danielstephenson.arbor.api.ModelPart.MAX_OFFSET + 1f, 0f),
                () -> block.rotation(0f, Float.POSITIVE_INFINITY, 0f),
                () -> block.context("sideways"),
                () -> dev.danielstephenson.arbor.api.ModelPart.item((dev.danielstephenson.arbor.api.ItemHandle) null),
                () -> dev.danielstephenson.arbor.api.ModelSpec.builder().build(),
                () -> dev.danielstephenson.arbor.api.ModelSpec.builder().part("Bad Name", block))) {
            boolean threw = false;
            try {
                bad.get();
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "a bad model input is refused");
        }
        var b = dev.danielstephenson.arbor.api.ModelSpec.builder();
        for (int i = 0; i < dev.danielstephenson.arbor.api.ModelSpec.MAX_PARTS; i++) {
            b.part("p" + i, block);
        }
        boolean full = false;
        try {
            b.part("one-too-many", block);
        } catch (IllegalStateException e) {
            full = true;
        }
        check(full, "a spec holds at most " + dev.danielstephenson.arbor.api.ModelSpec.MAX_PARTS + " parts");
        check(b.build().parts().size() == dev.danielstephenson.arbor.api.ModelSpec.MAX_PARTS, "a full spec builds");
        GameModels.checkInterpolation(0);
        GameModels.checkInterpolation(GameModels.MAX_INTERPOLATION);
        for (int bad : new int[] {-1, GameModels.MAX_INTERPOLATION + 1}) {
            boolean threw = false;
            try {
                GameModels.checkInterpolation(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "interpolation " + bad + " is refused");
        }
        check(GameModels.LEAVE_BLOCKS > dev.danielstephenson.arbor.api.Models.SEE_BLOCKS, "models: leaving needs more distance than entering");
        // maths: a block's centre sits at the offset whatever the turn; yaw 90 (west) moves +Z offsets to -X
        for (float yaw : new float[] {0f, 33f, 90f, 180f}) {
            for (float rz : new float[] {0f, 45f, 90f}) {
                var p = block.at(1f, 2f, 3f).scale(2f, 1f, 0.5f).rotation(10f, 20f, rz);
                float[] t = ModelMath.transform(yaw, p);
                double[] q = {t[3], t[4], t[5], t[6]};
                double[] corner = ModelMath.rotate(q, new double[] {0.5 * 2, 0.5 * 1, 0.5 * 0.5});
                double[] centre = {t[0] + corner[0], t[1] + corner[1], t[2] + corner[2]};
                double[] want = ModelMath.rotate(ModelMath.axis(1, -yaw), new double[] {1, 2, 3});
                check(Math.abs(centre[0] - want[0]) < 1e-5 && Math.abs(centre[1] - want[1]) < 1e-5
                        && Math.abs(centre[2] - want[2]) < 1e-5, "block centre stays at its offset, yaw " + yaw + " rz " + rz);
            }
        }
        float[] west = ModelMath.transform(90f, dev.danielstephenson.arbor.api.ModelPart.item("minecraft:stick").at(0f, 0f, 1f));
        check(Math.abs(west[0] + 1f) < 1e-5 && Math.abs(west[2]) < 1e-5, "yaw 90 (west) turns +Z to -X: " + west[0] + ", " + west[2]);
        dev.danielstephenson.arbor.api.Server bare = (dev.danielstephenson.arbor.api.Server) java.lang.reflect.Proxy.newProxyInstance(
                ReachChecks.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Server.class},
                (proxy, method, args) -> method.isDefault()
                        ? java.lang.invoke.MethodHandles.privateLookupIn(dev.danielstephenson.arbor.api.Server.class,
                                java.lang.invoke.MethodHandles.lookup()).unreflectSpecial(method, dev.danielstephenson.arbor.api.Server.class)
                                .bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args)
                        : null);
        try {
            bare.models();
            check(false, "the default models() throws");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("needs Arbor 0.8.0 or later"), "the default models() names the version: " + e.getMessage());
        }
        GameModels none = new GameModels(() -> null);
        try {
            none.forMod("m").create(new dev.danielstephenson.arbor.api.Location("minecraft:overworld", 1, 2, 3, 0f, 0f),
                    dev.danielstephenson.arbor.api.ModelSpec.builder().part("a", block).build());
            check(false, "creating before the server started throws");
        } catch (IllegalStateException e) {
            check(none.size() == 0, "a refused model is not kept");
        }
    }

    /** The 26.3 map colour table (id 0 transparent), read with javap from {@code MapColor}'s static initialiser. */
    private static final int[] MAP_BASE = {
        0x000000, 0x7FB238, 0xF7E9A3, 0xC7C7C7, 0xFF0000, 0xA0A0FF, 0xA7A7A7, 0x007C00,
        0xFFFFFF, 0xA4A8B8, 0x976D4D, 0x707070, 0x4040FF, 0x8F7748, 0xFFFCF5, 0xD87F33,
        0xB24CD8, 0x6699D8, 0xE5E533, 0x7FCC19, 0xF27FA5, 0x4C4C4C, 0x999999, 0x4C7F99,
        0x7F3FB2, 0x334CB2, 0x664C33, 0x667F33, 0x993333, 0x191919, 0xFAEE4D, 0x5CDBD5,
        0x4A80FF, 0x00D93A, 0x815631, 0x700200, 0xD1B1A1, 0x9F5224, 0x95576C, 0x706C8A,
        0xBA8524, 0x677535, 0xA04D4E, 0x392923, 0x876B62, 0x575C5C, 0x7A4958, 0x4C3E5C,
        0x4C3223, 0x4C522A, 0x8E3C2E, 0x251610, 0xBD3031, 0x943F61, 0x5C191D, 0x167E86,
        0x3A8E8C, 0x562C3E, 0x14B485, 0x646464, 0xD8AF93, 0x7FA796
    };

    /** Picture maps: the pure palette conversion, the owner mark, text limits, argument checks and the 0.9.0 default. */
    static void mapImageChecks() {
        MapPalette palette = new MapPalette(MAP_BASE);
        int[] shades = {180, 220, 255, 135};
        for (int id = 1; id < MAP_BASE.length; id++) {
            for (int shade = 0; shade < 4; shade++) {
                int rgb = MapPalette.scale(MAP_BASE[id], shades[shade]);
                byte b = palette.nearest(0xFF000000 | rgb, new java.util.HashMap<>());
                check(palette.rgbOf(b) == rgb, "an exact map colour maps to itself: id " + id + " shade " + shade);
            }
        }
        check(palette.nearest(0xFFFFFFFF, new java.util.HashMap<>()) == (byte) (8 * 4 + 2), "white is snow at full shade");
        check(palette.nearest(0xFF7FB238, new java.util.HashMap<>()) == (byte) (1 * 4 + 2), "the grass colour is grass at full shade");
        check(palette.nearest(0x7FFFFFFF, new java.util.HashMap<>()) == 0, "alpha 127 is transparent");
        check(palette.nearest(0x80FFFFFF, new java.util.HashMap<>()) == (byte) (8 * 4 + 2), "alpha 128 is opaque");
        check(palette.nearest(0x00112233, new java.util.HashMap<>()) == 0, "alpha 0 is transparent whatever the colour");
        check(MapPalette.scale(0xFFFFFF, 135) == 0x878787, "shade scaling uses integer division by 255");
        int[] image = new int[MapPalette.PIXELS];
        for (int i = 0; i < image.length; i++) {
            image[i] = i % 5 == 0 ? 0 : 0xFF000000 | (int) (i * 2654435761L);
        }
        byte[] converted = palette.convert(image);
        check(converted.length == MapPalette.PIXELS, "a converted image has 16384 bytes");
        check(converted[0] == 0 && converted[5] == 0, "transparent pixels stay byte 0");
        int[] again = new int[MapPalette.PIXELS];
        for (int i = 0; i < again.length; i++) {
            again[i] = converted[i] == 0 ? 0 : 0xFF000000 | palette.rgbOf(converted[i]);
        }
        check(java.util.Arrays.equals(converted, palette.convert(again)), "converting an already converted image changes nothing");
        for (int[] bad : new int[][] {null, new int[0], new int[MapPalette.PIXELS - 1], new int[MapPalette.PIXELS + 1]}) {
            boolean threw = false;
            try {
                palette.convert(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "a wrong-sized image is refused");
        }
        for (int[] bad : new int[][] {null, new int[1]}) {
            try {
                new MapPalette(bad);
                check(false, "a bad colour table is refused");
            } catch (IllegalArgumentException e) {
                check(true, "a bad colour table is refused");
            }
        }
        // owner mark
        int[] a = MapRules.center("emblems");
        int[] b = MapRules.center("worldmap");
        check(MapRules.isFar(a[0], a[1]) && MapRules.isFar(b[0], b[1]), "a mark is outside the world border");
        check(MapRules.isMarked("emblems", a[0], a[1]) && !MapRules.isMarked("emblems", b[0], b[1]), "a mark names its mod");
        check(a[0] != b[0] || a[1] != b[1], "two mods get different marks");
        check(!MapRules.isFar(0, 0) && !MapRules.isFar(29_999_872, -29_999_872) && !MapRules.isFar(128 * 1000, 0),
                "the centre of an ordinary map is never a mark");
        check(!MapRules.isMarked("emblems", 0, 0), "a map at the origin is nobody's picture map");
        long big = (long) MapRules.FAR * 2 * MapRules.BLOCKS_PER_STEP;
        check(big < Integer.MAX_VALUE, "the largest mark fits an int");
        // text limits
        MapRules.checkText(null, null);
        MapRules.checkText("Arms of Anna", java.util.List.of("one", "two"));
        for (java.util.function.Supplier<Object> bad : java.util.List.<java.util.function.Supplier<Object>>of(
                () -> { MapRules.checkText("x".repeat(dev.danielstephenson.arbor.api.MapImage.MAX_NAME + 1), null); return 0; },
                () -> { MapRules.checkText("tab\there", null); return 0; },
                () -> { MapRules.checkText(null, java.util.List.of("ok", "line\nbreak")); return 0; },
                () -> { MapRules.checkText(null, java.util.Collections.nCopies(dev.danielstephenson.arbor.api.MapImage.MAX_LORE_LINES + 1, "x")); return 0; },
                () -> { MapRules.checkText(null, java.util.Arrays.asList("a", null)); return 0; },
                () -> { MapRules.checkText(null, java.util.List.of("y".repeat(dev.danielstephenson.arbor.api.MapImage.MAX_LORE + 1))); return 0; })) {
            boolean threw = false;
            try {
                bad.get();
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "bad map text is refused");
        }
        // argument and state checks (no server)
        GameMapImages none = new GameMapImages(() -> null);
        var mine = none.forMod("m");
        try {
            mine.create(new int[3]);
            check(false, "a wrong-sized image is refused");
        } catch (IllegalArgumentException e) {
            check(true, "a wrong-sized image is refused before the server is asked");
        }
        try {
            mine.create(new int[MapPalette.PIXELS]);
            check(false, "creating before the server started throws");
        } catch (IllegalStateException e) {
            check(none.madeThisRun("m") == 0, "a refused picture map is not counted");
        }
        try {
            mine.get(1);
            check(false, "get before the server started throws");
        } catch (IllegalStateException e) {
            check(e.getMessage().contains("not started"), "get before the server started says so");
        }
        dev.danielstephenson.arbor.api.Server bare = (dev.danielstephenson.arbor.api.Server) java.lang.reflect.Proxy.newProxyInstance(
                ReachChecks.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Server.class},
                (proxy, method, args) -> method.isDefault()
                        ? java.lang.invoke.MethodHandles.privateLookupIn(dev.danielstephenson.arbor.api.Server.class,
                                java.lang.invoke.MethodHandles.lookup()).unreflectSpecial(method, dev.danielstephenson.arbor.api.Server.class)
                                .bindTo(proxy).invokeWithArguments(args == null ? new Object[0] : args)
                        : null);
        try {
            bare.mapImages();
            check(false, "the default mapImages() throws");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("needs Arbor 0.9.0 or later"), "the default mapImages() names the version: " + e.getMessage());
        }
    }

    static void run() {
        hologramChecks();
        effectChecks();
        modelChecks();
        mapImageChecks();
        EventBus bus = new EventBus(new CommandRegistry());
        Events events = bus.events("reach-smoke");
        List<String> seen = new ArrayList<>();
        events.onBeforeBlockInteract(e -> {
            seen.add(e.player().name() + " " + e.blockId() + " " + e.pos() + " " + e.dimension() + " " + e.handType());
            if (e.handType() == dev.danielstephenson.arbor.api.Hand.OFF_HAND) {
                e.cancel();
            }
        });
        events.onBeforeEntityInteract(e -> {
            seen.add("entity " + e.player().name() + " " + e.target().typeId() + " " + e.handType() + " " + e.item().count()
                    + " tagged " + e.target().hasTag("no_touch"));
            if (e.target().hasTag("no_touch")) {
                e.cancel();
            }
        });
        events.onBeforeMount(e -> {
            seen.add("mount " + e.rider().typeId() + " " + e.vehicle().typeId() + " " + e.player().isPresent());
            if (e.vehicle().hasTag("no_ride")) {
                e.cancel();
            }
        });
        events.onBeforeEntityBreed(e -> {
            seen.add("breed " + e.parent().typeId() + " " + e.partner().typeId());
            if (e.parent().hasTag("no_breed")) {
                e.cancel();
            }
        });
        events.onEntityBreed(e -> seen.add("bred " + e.parent().typeId() + " " + e.partner().typeId() + " " + e.child().typeId()));
        List<String> chats = new ArrayList<>();
        events.onChatFormat(e -> chats.add(e.player().name() + " " + e.original() + " -> " + e.content().plain()));
        List<PlayerMove> moves = new ArrayList<>();
        events.onPlayerMove(moves::add);
        Box area = Box.of(10, -64, 10, 5, 320, 5);   // corners in any order
        events.onEnterArea("test", "minecraft:overworld", area, p -> seen.add("enter " + p.name()));
        events.onLeaveArea("test", "minecraft:overworld", area, p -> seen.add("leave " + p.name()));
        List<String> menus = new ArrayList<>();
        events.onBeforeContainerOpen(e -> {
            if (e.title().equals("Barrel")) {
                e.cancel();
            }
        });
        events.onContainerOpen(e -> menus.add(e.player().name() + " " + e.menuType() + " " + e.title() + " " + e.pos().orElseThrow()));
        ArborBridge.install(bus);

        Walker steve = new Walker("Steve", 1);
        Object[] main = {new Lvl("minecraft:overworld"), Hand.MAIN_HAND, new DispatchSmokeTest.FakeHit()};
        Object[] off = {new Lvl("minecraft:overworld"), Hand.OFF_HAND, new DispatchSmokeTest.FakeHit()};
        check(!ArborBridge.cancel(HookPoint.BEFORE_BLOCK_INTERACT, steve, main), "main hand interaction allowed");
        check(ArborBridge.cancel(HookPoint.BEFORE_BLOCK_INTERACT, steve, off), "off hand interaction cancelled by the listener");
        check(seen.equals(List.of("Steve minecraft:oak_trapdoor 3, -61, -7 minecraft:overworld MAIN_HAND",
                "Steve minecraft:oak_trapdoor 3, -61, -7 minecraft:overworld OFF_HAND")), "interaction facade: " + seen);
        seen.clear();
        DispatchSmokeTest.FakeEntity cow = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_ENTITY_INTERACT, steve, new Object[] {cow, Hand.MAIN_HAND}), "entity interact allowed");
        cow.addTag("no_touch");
        check(ArborBridge.cancel(HookPoint.BEFORE_ENTITY_INTERACT, steve, new Object[] {cow, Hand.OFF_HAND}), "tagged entity interact cancelled");
        check(seen.equals(List.of("entity Steve minecraft:pig MAIN_HAND 0 tagged false",
                "entity Steve minecraft:pig OFF_HAND 0 tagged true")), "entity interaction facade: " + seen);
        seen.clear();

        // Mounting: the rider is the subject, the vehicle the second argument; a tagged vehicle refuses
        DispatchSmokeTest.FakeEntity boat = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_MOUNT, cow, boat), "mount allowed");
        boat.addTag("no_ride");
        check(ArborBridge.cancel(HookPoint.BEFORE_MOUNT, cow, boat), "tagged vehicle: mount cancelled");
        check(seen.equals(List.of("mount minecraft:pig minecraft:pig false", "mount minecraft:pig minecraft:pig false")),
                "mount facade: " + seen);
        seen.clear();
        // Breeding: cancel resets love on both parents (else the breed goal retries every tick); observe sees the child
        DispatchSmokeTest.FakeEntity mate = new DispatchSmokeTest.FakeEntity();
        DispatchSmokeTest.FakeEntity baby = new DispatchSmokeTest.FakeEntity();
        check(!ArborBridge.cancel(HookPoint.BEFORE_BREED, cow, mate), "breeding allowed");
        check(cow.loveResets == 0 && mate.loveResets == 0, "an allowed breeding keeps love");
        cow.addTag("no_breed");
        check(ArborBridge.cancel(HookPoint.BEFORE_BREED, cow, mate), "tagged parent: breeding cancelled");
        check(cow.loveResets == 1 && mate.loveResets == 1, "a cancelled breeding resets love on both parents");
        ArborBridge.cancel(HookPoint.ENTITY_BRED, cow, new Object[] {mate, baby});
        check(seen.equals(List.of("breed minecraft:pig minecraft:pig", "breed minecraft:pig minecraft:pig",
                "bred minecraft:pig minecraft:pig minecraft:pig")), "breed facade: " + seen);
        check(cow.loveResets == 1, "the observe-only hook never resets love");
        seen.clear();
        // Chat formatting: unchanged content leaves the arguments alone (the signed message is never touched)
        Object[] chatArgs = {new DispatchSmokeTest.FakeListener(), new DispatchSmokeTest.FakeChat("hello"),
                new DispatchSmokeTest.FakeComponent("hello")};
        Object keep = chatArgs[2];
        ArborBridge.rewriteArgs(HookPoint.CHAT_FORMAT, chatArgs);
        check(chats.size() == 1 && chats.get(0).endsWith("hello -> hello"), "chat format facade: " + chats);
        check(chatArgs[2] == keep, "unchanged chat: the component is not replaced");

        check(!ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Chest")), "chest allowed");
        check(ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Barrel")), "barrel cancelled by title");
        check(!ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, null), "no provider: no event, no cancel");
        ArborBridge.cancel(HookPoint.BEFORE_CONTAINER_OPEN, steve, new Prov("Chest"));
        ArborBridge.fire(HookPoint.CONTAINER_OPEN, steve, new Prov("ignored"));
        check(menus.equals(List.of("Steve minecraft:generic_9x3 Chest 3, -60, -7")), "container open facade: " + menus);
        // Moves: every 5th tick, only when the block changed; a player moving every tick gives 2 events in 10 ticks.
        Srv server = new Srv();
        server.players.add(steve);
        for (int tick = 1; tick <= 10; tick++) {
            steve.x = tick * 0.5;           // a new block every other tick
            ArborBridge.fire(HookPoint.SERVER_TICK, server);
        }
        check(moves.size() == 2, "10 ticks, 2 checks, 2 moves: " + moves.size());
        check(moves.get(0).from().isEmpty() && moves.get(1).from().isPresent(), "first sight has no from");
        check(moves.get(1).from().orElseThrow().blockPos().x() == 2 && moves.get(1).to().blockPos().x() == 5,
                "block positions: " + moves);
        steve.x = 5.9;                      // same block (5) as at the last check: nothing
        tickTimes(server, 5);
        check(moves.size() == 2, "same block: no event");
        // Area x 5..10: Steve is inside since the first check; walk out, in, to the nether and back, disconnect inside.
        check(seen.equals(List.of("enter Steve")), "first sight inside the area: entered once: " + seen);
        steve.x = 20;
        tickTimes(server, 5);
        check(seen.equals(List.of("enter Steve", "leave Steve")), "walked out: left once: " + seen);
        steve.x = 7;
        tickTimes(server, 5);
        steve.x = 8;
        tickTimes(server, 5);
        check(seen.equals(List.of("enter Steve", "leave Steve", "enter Steve")), "walked in, moved inside: entered once more: " + seen);
        steve.dimension = "minecraft:the_nether";
        tickTimes(server, 5);
        check(seen.size() == 4 && seen.get(3).equals("leave Steve"), "other dimension, same x/z, counts as outside: " + seen);
        steve.dimension = "minecraft:overworld";
        tickTimes(server, 5);
        check(seen.size() == 5 && seen.get(4).equals("enter Steve"), "back: entered again: " + seen);
        ArborBridge.fire(HookPoint.PLAYER_LEFT, steve);
        check(seen.size() == 6 && seen.get(5).equals("leave Steve"), "disconnect inside: leave fires: " + seen);
        ArborBridge.fire(HookPoint.PLAYER_LEFT, steve);
        check(seen.size() == 6, "a second leave does not fire twice");

        check(Box.of(1, 2, 3, 1, 2, 3).contains(new BlockPos(1, 2, 3)), "box corners are inclusive");
        check(!area.contains(new BlockPos(4, 0, 6)), "outside the box");
        check(GameSidebar.unique(java.util.Arrays.asList("a", "b", "a", null, null)).equals(List.of("a", "b", "a ", " ", "  ")),
                "sidebar lines: equal ones kept apart");
        worldProtection();
        System.out.println("ReachChecks: PASS");
    }

    /** A8: explosion list edits and cancel, the piston gate, and fire (a reused mutable position is copied). */
    private static void worldProtection() {
        EventBus bus = new EventBus(new CommandRegistry());
        Events events = bus.events("world-smoke");
        List<String> seen = new ArrayList<>();
        events.onBeforeExplosion(e -> {
            seen.add("boom " + e.dimension() + " " + e.center().blockPos() + " r" + e.radius() + " " + e.blocks());
            e.blocks().removeIf(b -> b.y() < 0);
            if (e.blocks().size() == 1) {
                e.cancel();
            }
        });
        events.onBeforePistonMove(e -> {
            seen.add("piston " + e.pos() + " " + e.direction() + " " + e.extending() + " " + e.moved() + " " + e.destroyed());
            if (e.moved().size() == 2) {
                e.cancel();
            }
        });
        events.onBeforeFireSpread(e -> {
            seen.add(e.kind() + " " + e.pos() + " " + e.blockId() + " " + e.from().map(Object::toString).orElse("-"));
            if (e.pos().x() == 7) {
                e.cancel();
            }
        });
        ArborBridge.install(bus);

        List<Object> blocks = new ArrayList<>(List.of(new Pos(1, 1, 1), new Pos(2, -5, 2), new Pos(3, 3, 3)));
        ArborBridge.fire(HookPoint.BEFORE_EXPLOSION, new Blast(), blocks);
        check(blocks.size() == 2 && ((Pos) blocks.get(1)).x == 3, "explosion: the removed block is out of the game's list");
        check(seen.get(0).equals("boom minecraft:overworld 5, 64, -3 r4.0 [1, 1, 1, 2, -5, 2, 3, 3, 3]"), "explosion facade: " + seen);
        blocks.remove(0);
        ArborBridge.fire(HookPoint.BEFORE_EXPLOSION, new Blast(), blocks);
        check(blocks.isEmpty(), "explosion: cancel clears the game's list");

        Dir east = new Dir();
        Object[] args = {new Lvl("minecraft:overworld"), new Pos(0, 2, 3), east};
        check(ArborBridge.gate(1, HookPoint.BEFORE_PISTON_MOVE, new Resolver(east), args) == 0, "piston: cancelled gate gives 0");
        check(seen.get(2).equals("piston 0, 2, 3 east true [1, 2, 3, 2, 2, 3] [3, 2, 3]"), "piston facade: " + seen.get(2));
        check(ArborBridge.gate(1, HookPoint.BEFORE_FIRE_IGNITE, new Object(),
                new Object[] {new Lvl("minecraft:overworld"), new Pos(7, 1, 1), new Pos(6, 1, 1)}) == 0, "fire: cancelled gate gives 0");
        Pos moving = new Pos(8, 1, 1);
        check(ArborBridge.gate(5, HookPoint.BEFORE_FIRE_IGNITE, new Object(),
                new Object[] {new Lvl("minecraft:overworld"), moving, new Pos(6, 1, 1)}) == 5, "fire: allowed gate keeps the odds");
        moving.x = 7;   // the game reuses the position: the event must have copied it
        check(ArborBridge.cancel(HookPoint.BEFORE_FIRE_BURN, new Object(), new Object[] {new Lvl("minecraft:overworld"), new Pos(7, 0, 0)}),
                "fire burn cancelled");
        check(seen.get(3).startsWith("ignite 7, 1, 1 ") && seen.get(3).endsWith(" 6, 1, 1"), "fire facade: " + seen.get(3));
        check(seen.get(4).startsWith("ignite 8, 1, 1 "), "mutable position copied: " + seen.get(4));
        check(seen.get(5).startsWith("burn 7, 0, 0 ") && seen.get(5).endsWith(" -"), "burn facade: " + seen.get(5));
    }

    private static void tickTimes(Srv server, int n) {
        for (int i = 0; i < n; i++) {
            ArborBridge.fire(HookPoint.SERVER_TICK, server);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }
}
