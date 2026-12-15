package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.Vec3;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Block states, containers, item entities and entity velocity, by reflection (the conveyor-belt API additions).
 * 26.3 names (javap on the server jar): {@code Level.hasChunkAt(BlockPos)}, {@code Level.getBlockState},
 * {@code Level.setBlock(BlockPos, BlockState, int)}, {@code BlockStateParser.serialize(BlockState)} /
 * {@code parseForBlock(HolderLookup, String, boolean).blockState()}, {@code BlockStateBase.canBeReplaced()} /
 * {@code canSurvive(LevelReader, BlockPos)}, {@code Level.getEntities(Entity, AABB, Predicate)},
 * {@code HopperBlockEntity.getContainerAt(Level, BlockPos)} / {@code addItem(Container, Container, ItemStack,
 * Direction)}, {@code WorldlyContainer.getSlotsForFace / canTakeItemThroughFace}, {@code Container.getItem /
 * removeItem / setChanged}, {@code ItemEntity(Level, x, y, z, ItemStack, dx, dy, dz)} / {@code getItem} /
 * {@code setItem} / {@code setExtendedLifetime}, {@code Entity.getDeltaMovement / setDeltaMovement / onGround /
 * discard / tickCount}, {@code ServerChunkCache.sendToTrackingPlayers}, {@code ClientboundSetEntityMotionPacket(int,
 * Vec3)}, {@code Vec3(double, double, double)}.
 */
final class WorldAccess {
    private static final String P = "net.minecraft.";

    /** The running game server, set by the event bus as soon as a hook sees it (null before). */
    static volatile Object server;

    private WorldAccess() {}

    // ---- blocks ----

    private static Object blockPos(Object g, int x, int y, int z) throws ReflectiveOperationException {
        return Reflect.create(Reflect.gameClass(g, P + "core.BlockPos"), x, y, z);
    }

    private static boolean loaded(Object level, Object pos) {
        return GameAccess.unchecked("Level.hasChunkAt", () -> (Boolean) Reflect.call(level, "hasChunkAt", pos));
    }

    static boolean isLoaded(Object srv, Location at) {
        Optional<Object> level = GameAccess.level(srv, at.dimension());
        return level.isPresent() && GameAccess.unchecked("loaded", () -> {
            var p = at.blockPos();
            return loaded(level.get(), blockPos(srv, p.x(), p.y(), p.z()));
        });
    }

    static Optional<String> blockState(Object srv, Location at) {
        Optional<Object> level = GameAccess.level(srv, at.dimension());
        if (level.isEmpty()) {
            return Optional.empty();
        }
        return GameAccess.unchecked("block state", () -> {
            var p = at.blockPos();
            Object pos = blockPos(srv, p.x(), p.y(), p.z());
            if (!loaded(level.get(), pos)) {
                return Optional.empty();
            }
            Object state = Reflect.call(level.get(), "getBlockState", pos);
            return Optional.of((String) Reflect.call(Reflect.gameClass(srv, P + "commands.arguments.blocks.BlockStateParser"),
                    "serialize", state));
        });
    }

    /**
     * One loaded chunk's surface (see {@code Server.chunkSurface}). 26.3 names (javap): {@code ServerChunkCache.getChunkNow(int,
     * int)} (null when not loaded, never loads), {@code ChunkAccess.getHeight(Heightmap.Types, int, int)} (the y of the top block, minY - 1 when empty), {@code ChunkAccess.getMinY()}, {@code LevelChunk.getBlockState(BlockPos)}, {@code BlockState.getBlock()},
     * {@code BuiltInRegistries.BLOCK.getKey(Block)}, {@code BlockStateBase.getMapColor(BlockGetter, BlockPos)}, {@code MapColor.id}.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Optional<dev.danielstephenson.arbor.api.ChunkSurface> chunkSurface(Object srv, String dimension, int cx, int cz,
            dev.danielstephenson.arbor.api.ChunkSurface.Kind kind) {
        Optional<Object> level = GameAccess.level(srv, dimension);
        if (level.isEmpty()) {
            return Optional.empty();
        }
        return GameAccess.unchecked("chunk surface", () -> {
            Object chunk = Reflect.call(Reflect.call(level.get(), "getChunkSource"), "getChunkNow", cx, cz);
            if (chunk == null) {
                return Optional.empty();
            }
            Class<?> typesClass = Reflect.gameClass(srv, P + "world.level.levelgen.Heightmap$Types");
            Object type = Enum.valueOf((Class<Enum>) typesClass.asSubclass(Enum.class), kind.name());
            Object blocks = Reflect.gameClass(srv, P + "core.registries.BuiltInRegistries").getField("BLOCK").get(null);
            Class<?> posClass = Reflect.gameClass(srv, P + "core.BlockPos");
            int minY = (Integer) Reflect.call(chunk, "getMinY");
            int[] top = new int[256];
            int[] index = new int[256];
            int[] color = new int[256];
            List<String> palette = new ArrayList<>();
            java.util.Map<Object, Integer> byBlock = new java.util.IdentityHashMap<>();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int i = z * 16 + x;
                    int y = (Integer) Reflect.call(chunk, "getHeight", type, x, z);   // the top block itself (first free y minus 1)
                    top[i] = y;
                    if (y < minY) {
                        index[i] = paletteIndex(palette, byBlock, "minecraft:air", "minecraft:air");
                        continue;
                    }
                    Object pos = Reflect.create(posClass, cx * 16 + x, y, cz * 16 + z);
                    Object state = Reflect.call(chunk, "getBlockState", pos);
                    Object block = Reflect.call(state, "getBlock");
                    String id = String.valueOf(Reflect.call(blocks, "getKey", block));
                    index[i] = paletteIndex(palette, byBlock, block, id);
                    color[i] = (Integer) Reflect.gameClass(srv, P + "world.level.material.MapColor")
                            .getField("id").get(Reflect.call(state, "getMapColor", level.get(), pos));
                }
            }
            return Optional.of(new dev.danielstephenson.arbor.api.ChunkSurface(dimension, cx, cz, minY, top, index,
                    List.copyOf(palette), color));
        });
    }

    private static int paletteIndex(List<String> palette, java.util.Map<Object, Integer> byBlock, Object key, String id) {
        return byBlock.computeIfAbsent(key, k -> {
            int at = palette.indexOf(id);
            if (at >= 0) {
                return at;
            }
            palette.add(id);
            return palette.size() - 1;
        });
    }

    static boolean setBlockState(Object srv, Location at, String stateString, boolean onlyIfReplaceable) {
        Optional<Object> level = GameAccess.level(srv, at.dimension());
        if (level.isEmpty() || stateString == null) {
            return false;
        }
        return GameAccess.unchecked("set block state", () -> {
            var p = at.blockPos();
            Object pos = blockPos(srv, p.x(), p.y(), p.z());
            if (!loaded(level.get(), pos) || !(Boolean) Reflect.call(level.get(), "isInWorldBounds", pos)) {
                return false;
            }
            Object registry = Reflect.gameClass(srv, P + "core.registries.BuiltInRegistries").getField("BLOCK").get(null);
            Object state;
            try {
                Object result = Reflect.call(Reflect.gameClass(srv, P + "commands.arguments.blocks.BlockStateParser"),
                        "parseForBlock", registry, stateString, false);
                state = Reflect.call(result, "blockState");
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;   // a state string the game does not know
            }
            if (onlyIfReplaceable) {
                Object old = Reflect.call(level.get(), "getBlockState", pos);
                if (!(Boolean) Reflect.call(old, "canBeReplaced") || !(Boolean) Reflect.call(state, "canSurvive", level.get(), pos)) {
                    return false;
                }
            }
            return (Boolean) Reflect.call(level.get(), "setBlock", pos, state, 3);
        });
    }

    // ---- entities ----

    static List<Object> entitiesInBox(Object srv, String dimension, double x1, double y1, double z1,
                                      double x2, double y2, double z2) {
        Optional<Object> level = GameAccess.level(srv, dimension);
        if (level.isEmpty()) {
            return List.of();
        }
        return GameAccess.unchecked("Level.getEntities", () -> {
            Object box = Reflect.create(Reflect.gameClass(srv, P + "world.phys.AABB"), x1, y1, z1, x2, y2, z2);
            return new ArrayList<Object>((List<?>) Reflect.call(level.get(), "getEntities", (Object) null, box));
        });
    }

    static Vec3 velocity(Object entity) {
        return GameAccess.unchecked("Entity.getDeltaMovement", () -> {
            Object v = Reflect.call(entity, "getDeltaMovement");
            return new Vec3((Double) Reflect.call(v, "x"), (Double) Reflect.call(v, "y"), (Double) Reflect.call(v, "z"));
        });
    }

    /** Sets the velocity and sends it to the clients that track the entity (an item entity moves by it next tick). */
    static void setVelocity(Object entity, Vec3 v) {
        GameAccess.unchecked("Entity.setDeltaMovement", () -> {
            Object vec = Reflect.create(Reflect.gameClass(entity, P + "world.phys.Vec3"), v.x(), v.y(), v.z());
            Reflect.call(entity, "setDeltaMovement", vec);
            Object level = Reflect.call(entity, "level");
            if (Reflect.gameClass(entity, P + "server.level.ServerLevel").isInstance(level)) {
                Object packet = Reflect.create(Reflect.gameClass(entity, P + "network.protocol.game.ClientboundSetEntityMotionPacket"),
                        Reflect.call(entity, "getId"), vec);
                Reflect.call(Reflect.call(level, "getChunkSource"), "sendToTrackingPlayersAndSelf", entity, packet);
            }
            return null;
        });
    }

    static boolean onGround(Object entity) {
        return GameAccess.unchecked("Entity.onGround", () -> (Boolean) Reflect.call(entity, "onGround"));
    }

    static int ageTicks(Object entity) {
        return GameAccess.unchecked("Entity.tickCount", () -> entity.getClass().getField("tickCount").getInt(entity));
    }

    private static boolean isItemEntity(Object entity) {
        return GameAccess.unchecked("ItemEntity", () -> Reflect.gameClass(entity, P + "world.entity.item.ItemEntity").isInstance(entity));
    }

    static Optional<dev.danielstephenson.arbor.api.ItemView> itemStack(Object entity) {
        if (!isItemEntity(entity)) {
            return Optional.empty();
        }
        return Optional.of(GameAccess.itemView(GameAccess.unchecked("ItemEntity.getItem", () -> Reflect.call(entity, "getItem"))));
    }

    static boolean extendItemLifetime(Object entity) {
        if (!isItemEntity(entity)) {
            return false;
        }
        GameAccess.unchecked("ItemEntity.setExtendedLifetime", () -> Reflect.call(entity, "setExtendedLifetime"));
        return true;
    }

    static void remove(Object entity) {
        GameAccess.unchecked("Entity.discard", () -> Reflect.call(entity, "discard"));
    }

    /** Adds a new item entity with no velocity (null when the dimension is unknown or the game refused). */
    private static Object addItemEntity(Object srv, Location at, Object stack, boolean still) throws ReflectiveOperationException {
        Optional<Object> level = GameAccess.level(srv, at.dimension());
        if (level.isEmpty()) {
            return null;
        }
        Class<?> itemEntity = Reflect.gameClass(srv, P + "world.entity.item.ItemEntity");
        Object e = still ? Reflect.create(itemEntity, level.get(), at.x(), at.y(), at.z(), stack, 0.0, 0.0, 0.0)
                : Reflect.create(itemEntity, level.get(), at.x(), at.y(), at.z(), stack);
        return (Boolean) Reflect.call(level.get(), "addFreshEntity", e) ? e : null;
    }

    /** {@code ItemHandle.drop}: a stack built by {@link ItemAccess#stack}, dropped with the usual toss. */
    static Object dropStack(Object srv, Location at, Object stack) {
        return GameAccess.unchecked("drop item", () -> addItemEntity(srv, at, stack, false));
    }

    // ---- containers ----

    private static Object direction(Object g, String face) throws ReflectiveOperationException {
        Class<?> d = Reflect.gameClass(g, P + "core.Direction");
        Object dir = face == null ? null : Reflect.call(d, "byName", face);
        if (dir == null) {
            throw new IllegalArgumentException("face must be up, down, north, south, east or west: " + face);
        }
        return dir;
    }

    /** The container the game's hoppers see at a position ({@code HopperBlockEntity.getContainerAt}); null if none or unloaded. */
    private static Object container(Object srv, Location at) throws ReflectiveOperationException {
        Optional<Object> level = GameAccess.level(srv, at.dimension());
        if (level.isEmpty()) {
            return null;
        }
        var p = at.blockPos();
        Object pos = blockPos(srv, p.x(), p.y(), p.z());
        if (!loaded(level.get(), pos)) {
            return null;
        }
        return Reflect.call(Reflect.gameClass(srv, P + "world.level.block.entity.HopperBlockEntity"), "getContainerAt", level.get(), pos);
    }

    static boolean isContainer(Object srv, Location at) {
        return GameAccess.unchecked("HopperBlockEntity.getContainerAt", () -> container(srv, at) != null);
    }

    static Object takeItem(Object srv, Location from, String face, int count, Location dropAt) {
        return GameAccess.unchecked("container take", () -> {
            Object c = container(srv, from);
            if (c == null || count < 1) {
                return null;
            }
            Object dir = direction(srv, face);
            Class<?> worldly = Reflect.gameClass(srv, P + "world.WorldlyContainer");
            int[] slots;
            if (worldly.isInstance(c)) {
                slots = (int[]) Reflect.call(c, "getSlotsForFace", dir);
            } else {
                int n = (Integer) Reflect.call(c, "getContainerSize");
                slots = new int[n];
                for (int i = 0; i < n; i++) {
                    slots[i] = i;
                }
            }
            for (int slot : slots) {
                Object stack = Reflect.call(c, "getItem", slot);
                if ((Boolean) Reflect.call(stack, "isEmpty")) {
                    continue;
                }
                if (worldly.isInstance(c) && !(Boolean) Reflect.call(c, "canTakeItemThroughFace", slot, stack, dir)) {
                    continue;
                }
                Object taken = Reflect.call(c, "removeItem", slot, Math.min(count, (Integer) Reflect.call(stack, "getCount")));
                if ((Boolean) Reflect.call(taken, "isEmpty")) {
                    continue;
                }
                Reflect.call(c, "setChanged");
                Object entity = addItemEntity(srv, dropAt, taken, true);
                if (entity == null) {
                    // the game refused the entity: put the items back (never lose them)
                    Object rest = Reflect.call(Reflect.gameClass(srv, P + "world.level.block.entity.HopperBlockEntity"),
                            "addItem", null, c, taken, dir);
                    if (!(Boolean) Reflect.call(rest, "isEmpty")) {
                        addItemEntity(srv, from, rest, false);
                    }
                }
                return entity;
            }
            return null;
        });
    }

    static int insertItem(Object srv, Object itemEntity, Location into, String face, int max) {
        return GameAccess.unchecked("container insert", () -> {
            Object c = container(srv, into);
            if (c == null || max < 1 || !isItemEntity(itemEntity)) {
                return 0;
            }
            Object stack = Reflect.call(itemEntity, "getItem");
            int have = (Integer) Reflect.call(stack, "getCount");
            if (have < 1) {
                return 0;
            }
            int n = Math.min(max, have);
            Object offer = Reflect.call(stack, "copyWithCount", n);
            Object rest = Reflect.call(Reflect.gameClass(srv, P + "world.level.block.entity.HopperBlockEntity"),
                    "addItem", null, c, offer, direction(srv, face));
            int moved = n - (Integer) Reflect.call(rest, "getCount");
            if (moved > 0) {
                if (moved == have) {
                    Reflect.call(itemEntity, "discard");
                } else {
                    Reflect.call(itemEntity, "setItem", Reflect.call(stack, "copyWithCount", have - moved));
                }
            }
            return moved;
        });
    }
}
