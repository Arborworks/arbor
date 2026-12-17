package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.MapImage;
import dev.danielstephenson.arbor.api.MapImages;
import dev.danielstephenson.arbor.api.Player;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Picture maps: real locked maps of the game, so the picture is saved by the game and survives removing the mod
 * (docs/hooks.md "Map images", design in docs/design-map-images.md). 26.3 names (javap on the server jar):
 * <ul>
 * <li>{@code ServerLevel.getFreeMapId()} (the game's own counter, {@code MapIndex}), {@code ServerLevel.setMapData(MapId,
 *     MapItemSavedData)} and {@code Level.getMapData(MapId)} (both through {@code MinecraftServer.getDataStorage()}),
 *     {@code MapId(int)}/{@code id()}.</li>
 * <li>{@code MapItemSavedData.createFresh(double, double, byte, boolean, boolean, ResourceKey)} (centre = the 128-block
 *     square holding the point at scale 0), {@code locked()} (a copy with {@code locked = true}), the public fields
 *     {@code centerX}, {@code centerZ}, {@code scale}, {@code locked}, {@code colors} (16384 bytes, index x + 128 y),
 *     {@code updateColor(int, int, byte)} (writes a changed pixel and marks it for every holding player),
 *     {@code SavedData.setDirty()}.</li>
 * <li>{@code MapColor.byId(int)}, public {@code MapColor.col} (RGB) and {@code MapColor.NONE}; the shades 180, 220, 255, 135 of
 *     {@code MapColor$Brightness}; {@code MapColor.getPackedId} is {@code id * 4 + brightness id}.</li>
 * <li>{@code Items.FILLED_MAP}, {@code DataComponents.MAP_ID / CUSTOM_NAME / LORE}, {@code ItemLore(List)}.</li>
 * <li>{@code BlockableEventLoop.isSameThread()} on the server.</li>
 * </ul>
 * A locked map is not changed by the world ({@code MapItem.inventoryTick} calls {@code update} only when {@code locked} is false),
 * a cartography table copies the stack (same {@code map_id}), and neither a cartography table nor a crafting grid scales a
 * locked map; only the glass-pane step would lock, and a locked map is skipped. The map is created with no position
 * tracking, so no player marker is drawn on it.
 */
final class GameMapImages {
    private static final String P = "net.minecraft.";
    private static final String OVERWORLD = "minecraft:overworld";

    private final Supplier<Object> server;
    private final Map<String, Integer> madeThisRun = new HashMap<>();
    private MapPalette palette;

    GameMapImages(Supplier<Object> server) {
        this.server = server;
    }

    MapImages forMod(String modId) {
        return new MapImages() {
            @Override public MapImage create(int[] argb) { return make(modId, argb); }
            @Override public Optional<MapImage> get(int mapId) { return find(modId, mapId); }
        };
    }

    /** New pictures this mod made since the server started. */
    int madeThisRun(String modId) {
        return madeThisRun.getOrDefault(modId, 0);
    }

    private Object requireServer() {
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        boolean same = GameAccess.unchecked("MinecraftServer.isSameThread", () -> (Boolean) Reflect.call(s, "isSameThread"));
        if (!same) {
            throw new IllegalStateException("map images are used on the server thread only");
        }
        return s;
    }

    private Object overworld(Object s) {
        return GameAccess.level(s, OVERWORLD).orElseThrow(() -> new IllegalStateException("the overworld is not loaded"));
    }

    private MapPalette palette(Object level) {
        if (palette == null) {
            palette = GameAccess.unchecked("MapColor table", () -> {
                Class<?> colors = Reflect.gameClass(level, P + "world.level.material.MapColor");
                Object none = colors.getField("NONE").get(null);
                Field col = colors.getField("col");
                int[] base = new int[MapPalette.SLOTS];
                int used = 1;
                for (int id = 1; id < MapPalette.SLOTS; id++) {
                    Object c = Reflect.call(colors, "byId", id);
                    if (c == none) {
                        continue;
                    }
                    base[id] = col.getInt(c);
                    used = id + 1;
                }
                return new MapPalette(java.util.Arrays.copyOf(base, used));
            });
        }
        return palette;
    }

    private MapImage make(String modId, int[] argb) {
        if (argb == null || argb.length != MapPalette.PIXELS) {
            throw new IllegalArgumentException("a map image has exactly " + MapPalette.PIXELS + " pixels (128 x 128), got "
                    + (argb == null ? "null" : String.valueOf(argb.length)));
        }
        Object s = requireServer();
        if (madeThisRun(modId) >= MapImages.MAX_NEW_PER_RUN) {
            throw new IllegalStateException("mod " + modId + " already made " + MapImages.MAX_NEW_PER_RUN
                    + " picture maps in this run; change an existing one with setPixels");
        }
        Object level = overworld(s);
        byte[] bytes = palette(level).convert(argb);
        int id = GameAccess.unchecked("create a picture map", () -> {
            int[] c = MapRules.center(modId);
            Class<?> data = Reflect.gameClass(level, P + "world.level.saveddata.maps.MapItemSavedData");
            Object fresh = Reflect.call(data, "createFresh", (double) c[0], (double) c[1], (byte) 0, false, false,
                    Reflect.call(level, "dimension"));
            Object locked = Reflect.call(fresh, "locked");
            System.arraycopy(bytes, 0, (byte[]) data.getField("colors").get(locked), 0, bytes.length);
            Object mapId = Reflect.call(level, "getFreeMapId");
            Reflect.call(level, "setMapData", mapId, locked);
            Reflect.call(locked, "setDirty");
            return (Integer) Reflect.call(mapId, "id");
        });
        madeThisRun.merge(modId, 1, Integer::sum);
        return new Pic(modId, id);
    }

    private Optional<MapImage> find(String modId, int mapId) {
        Object s = requireServer();
        return dataOf(modId, overworld(s), mapId) == null ? Optional.empty() : Optional.of(new Pic(modId, mapId));
    }

    /** The saved data of this mod's picture map, or null for any other map (never loads a player's map into use). */
    private Object dataOf(String modId, Object level, int mapId) {
        if (mapId < 0) {
            return null;
        }
        return GameAccess.unchecked("read a map", () -> {
            Object id = Reflect.create(Reflect.gameClass(level, P + "world.level.saveddata.maps.MapId"), mapId);
            Object data = Reflect.call(level, "getMapData", id);
            if (data == null) {
                return null;
            }
            Class<?> type = data.getClass();
            boolean ours = type.getField("locked").getBoolean(data) && type.getField("scale").getByte(data) == 0
                    && MapRules.isMarked(modId, type.getField("centerX").getInt(data), type.getField("centerZ").getInt(data));
            return ours ? data : null;
        });
    }

    private final class Pic implements MapImage {
        private final String modId;
        private final int id;

        Pic(String modId, int id) {
            this.modId = modId;
            this.id = id;
        }

        @Override public int id() {
            return id;
        }

        @Override public void setPixels(int[] argb) {
            if (argb == null || argb.length != MapPalette.PIXELS) {
                throw new IllegalArgumentException("a map image has exactly " + MapPalette.PIXELS + " pixels (128 x 128), got "
                        + (argb == null ? "null" : String.valueOf(argb.length)));
            }
            Object s = requireServer();
            Object level = overworld(s);
            Object data = dataOf(modId, level, id);
            if (data == null) {
                throw new IllegalStateException("map " + id + " is not a picture map of mod " + modId);
            }
            byte[] bytes = palette(level).convert(argb);
            GameAccess.unchecked("redraw a map", () -> {
                byte[] colors = (byte[]) data.getClass().getField("colors").get(data);
                Method update = data.getClass().getMethod("updateColor", int.class, int.class, byte.class);
                for (int i = 0; i < bytes.length; i++) {
                    if (colors[i] != bytes[i]) {
                        update.invoke(data, i % MapPalette.SIDE, i / MapPalette.SIDE, bytes[i]);
                    }
                }
                Reflect.call(data, "setDirty");
                return null;
            });
        }

        @Override public boolean give(Player player, String name, List<String> lore) {
            MapRules.checkText(name, lore);
            if (player == null) {
                throw new IllegalArgumentException("no player");
            }
            requireServer();
            Object handle = player.handle();
            try {
                Object stack = GameAccess.unchecked("filled map stack", () -> {
                    Class<?> components = Reflect.gameClass(handle, P + "core.component.DataComponents");
                    Class<?> items = Reflect.gameClass(handle, P + "world.item.Items");
                    Object made = Reflect.create(Reflect.gameClass(handle, P + "world.item.ItemStack"),
                            items.getField("FILLED_MAP").get(null), 1);
                    Reflect.call(made, "set", components.getField("MAP_ID").get(null),
                            Reflect.create(Reflect.gameClass(handle, P + "world.level.saveddata.maps.MapId"), id));
                    if (name != null) {
                        Reflect.call(made, "set", components.getField("CUSTOM_NAME").get(null), GameAccess.text(handle, name));
                    }
                    if (lore != null && !lore.isEmpty()) {
                        List<Object> lines = new ArrayList<>();
                        for (String line : lore) {
                            lines.add(GameAccess.text(handle, line));
                        }
                        Reflect.call(made, "set", components.getField("LORE").get(null),
                                Reflect.create(Reflect.gameClass(handle, P + "world.item.component.ItemLore"), lines));
                    }
                    return made;
                });
                ItemAccess.give(handle, stack);
                return true;
            } catch (IllegalStateException e) {
                System.err.println("[arbor] map give failed: " + e.getMessage());
                return false;
            }
        }
    }
}
