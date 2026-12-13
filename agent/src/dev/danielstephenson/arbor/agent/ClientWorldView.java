package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ClientWorld;

/**
 * The read-only world view of {@link ClientWorld}, over the game's loaded client level. Game names (javap, 26.3):
 * {@code Minecraft.level} ({@code ClientLevel}), {@code Minecraft.player} ({@code LocalPlayer}),
 * {@code Entity.getX/getY/getZ/getYRot}, {@code Level.getChunk(int, int, ChunkStatus, boolean)} (null when not
 * loaded), {@code ChunkStatus.FULL}, {@code ChunkAccess.getHeight(Heightmap.Types, int, int)},
 * {@code ChunkAccess.getBlockState(BlockPos)}, {@code BlockStateBase.getMapColor(BlockGetter, BlockPos)},
 * {@code MapColor.col} (public final int, RGB), {@code MapColor.NONE}, {@code Heightmap.Types.WORLD_SURFACE},
 * {@code Level.dimension().identifier()}.
 *
 * <p>Only the chunks the client already holds are read, and only the top of a column, like a paper map.
 */
final class ClientWorldView implements ClientWorld {
    /** How far down from the surface height a see-through block (map color NONE) is looked through. */
    private static final int SEE_THROUGH = 24;

    private final Object mc;
    private final Class<?> blockPosClass;
    private final Object full;
    private final Object surface;
    private final Object none;
    private int cachedX = Integer.MIN_VALUE;
    private int cachedZ = Integer.MIN_VALUE;
    private Object cachedChunk;
    private Object cachedLevel;

    private ClientWorldView(Object mc) throws ReflectiveOperationException {
        this.mc = mc;
        blockPosClass = Reflect.gameClass(mc, "net.minecraft.core.BlockPos");
        full = Reflect.gameClass(mc, "net.minecraft.world.level.chunk.status.ChunkStatus").getField("FULL").get(null);
        surface = Reflect.gameClass(mc, "net.minecraft.world.level.levelgen.Heightmap$Types").getField("WORLD_SURFACE").get(null);
        none = Reflect.gameClass(mc, "net.minecraft.world.level.material.MapColor").getField("NONE").get(null);
    }

    /** The view for the running client, or null when there is no level or player (title screen, joining). */
    static ClientWorld of(Object mc) {
        if (mc == null) {
            return null;
        }
        return GameAccess.unchecked("ClientWorld", () -> {
            Object level = Facades.field(mc, "level");
            Object player = Facades.field(mc, "player");
            return level == null || player == null ? null : new ClientWorldView(mc);
        });
    }

    @Override public double x() { return num("getX"); }
    @Override public double y() { return num("getY"); }
    @Override public double z() { return num("getZ"); }
    @Override public float yaw() { return (float) num("getYRot"); }
    @Override public String dimension() {
        Object level = level();
        return level == null ? "" : GameAccess.dimension(level);
    }

    // The level and player are read again on every call: they change on a dimension change or a respawn, and
    // are gone on the title screen, so a view kept across frames never reads a stale one.
    private Object level() { return GameAccess.unchecked("Minecraft.level", () -> Facades.field(mc, "level")); }

    private Object player() { return GameAccess.unchecked("Minecraft.player", () -> Facades.field(mc, "player")); }

    private double num(String getter) {
        Object player = player();
        return player == null ? 0 : GameAccess.unchecked("player " + getter, () -> ((Number) Reflect.call(player, getter)).doubleValue());
    }

    @Override public int topColor(int x, int z) {
        if (Math.abs(x - Math.floor(x())) > MAX_RANGE || Math.abs(z - Math.floor(z())) > MAX_RANGE) {
            return 0;
        }
        Object level = level();
        if (level == null) {
            return 0;
        }
        return GameAccess.unchecked("ClientWorld.topColor", () -> {
            Object chunk = chunk(level, x >> 4, z >> 4);
            if (chunk == null) {
                return 0;
            }
            int top = ((Number) Reflect.call(chunk, "getHeight", surface, x & 15, z & 15)).intValue() - 1;
            int min = ((Number) Reflect.call(chunk, "getMinY")).intValue();
            for (int y = top; y >= min && y > top - SEE_THROUGH; y--) {
                Object pos = Reflect.create(blockPosClass, x, y, z);
                Object state = Reflect.call(chunk, "getBlockState", pos);
                Object color = Reflect.call(state, "getMapColor", level, pos);
                if (color != none) {
                    return 0xFF000000 | ((Number) color.getClass().getField("col").get(color)).intValue();
                }
            }
            return 0;
        });
    }

    @Override public int topHeight(int x, int z) {
        if (Math.abs(x - Math.floor(x())) > MAX_RANGE || Math.abs(z - Math.floor(z())) > MAX_RANGE) {
            return Integer.MIN_VALUE;
        }
        Object level = level();
        if (level == null) {
            return Integer.MIN_VALUE;
        }
        return GameAccess.unchecked("ClientWorld.topHeight", () -> {
            Object chunk = chunk(level, x >> 4, z >> 4);
            return chunk == null ? Integer.MIN_VALUE
                    : ((Number) Reflect.call(chunk, "getHeight", surface, x & 15, z & 15)).intValue() - 1;
        });
    }

    /** The loaded chunk, or null. Only a chunk that exists is remembered, so one that loads later is seen. */
    private Object chunk(Object level, int cx, int cz) throws ReflectiveOperationException {
        if (level == cachedLevel && cx == cachedX && cz == cachedZ && cachedChunk != null) {
            return cachedChunk;
        }
        Object chunk = Reflect.call(level, "getChunk", cx, cz, full, false);
        if (chunk == null) {
            cachedChunk = null;
            return null;
        }
        cachedLevel = level;
        cachedX = cx;
        cachedZ = cz;
        cachedChunk = chunk;
        return chunk;
    }
}
