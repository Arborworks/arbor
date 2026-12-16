package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Location;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * What the API does to game objects, by reflection. 26.3 names (javap; docs/hooks.md):
 * {@code Entity.getUUID/getX/getY/getZ/getYRot/getXRot/level}, {@code Level.dimension},
 * {@code ResourceKey.identifier}, {@code ServerLevel.getServer}, {@code MinecraftServer.getAllLevels/
 * getPlayerList}, {@code ServerPlayer.teleportTo(ServerLevel, double, double, double, Set<Relative>,
 * float, float, boolean)}, {@code ServerPlayer.sendSystemMessage(Component, boolean overlay)},
 * {@code ServerPlayer.connection} + {@code ServerCommonPacketListenerImpl.send(Packet)},
 * {@code ClientboundSetTitleTextPacket/SetSubtitleTextPacket/SetTitlesAnimationPacket},
 * {@code PlayerList.getPlayers/getPlayer(UUID)/getPlayerByName/broadcastSystemMessage(Component, boolean)},
 * {@code Level.getBlockState(BlockPos)}, {@code BlockState.getBlock}, {@code BuiltInRegistries.BLOCK},
 * {@code Registry.getKey}, {@code Component.literal}, {@code Commands.hasPermission(Commands.LEVEL_*)}
 * tested on a {@code CommandSourceStack} ({@code ServerPlayer.createCommandSourceStack()} for a player).
 *
 * <p>Methods throw {@link IllegalStateException} when the game does not have what they need; the
 * API layer turns that into a fallback (false, empty) and a log line, never an exception into the game.
 */
final class GameAccess {
    private static final String[] LEVELS = {"LEVEL_ALL", "LEVEL_MODERATORS", "LEVEL_GAMEMASTERS", "LEVEL_ADMINS", "LEVEL_OWNERS"};

    private GameAccess() {}

    @FunctionalInterface
    interface Call<T> {
        T run() throws ReflectiveOperationException;
    }

    static <T> T unchecked(String what, Call<T> call) {
        try {
            return call.run();
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(what + " is not available on this game version: " + e, e);
        }
    }

    static UUID uuid(Object entity) {
        return (UUID) unchecked("Entity.getUUID", () -> Reflect.call(entity, "getUUID"));
    }

    static String dimension(Object level) {
        return unchecked("Level.dimension", () ->
                Reflect.call(Reflect.call(level, "dimension"), "identifier").toString());
    }

    static Location location(Object entity) {
        return unchecked("player location", () -> new Location(
                dimension(Reflect.call(entity, "level")),
                (Double) Reflect.call(entity, "getX"), (Double) Reflect.call(entity, "getY"),
                (Double) Reflect.call(entity, "getZ"),
                (Float) Reflect.call(entity, "getYRot"), (Float) Reflect.call(entity, "getXRot")));
    }

    static Optional<Object> level(Object server, String dimension) {
        return unchecked("MinecraftServer.getAllLevels", () -> {
            for (Object level : (Iterable<?>) Reflect.call(server, "getAllLevels")) {
                if (dimension(level).equals(dimension)) {
                    return Optional.of(level);
                }
            }
            return Optional.empty();
        });
    }

    /**
     * {@code ServerPlayer.awardRecipes(Collection<RecipeHolder>)} with the holders from
     * {@code MinecraftServer.getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, id))}; unknown or bad
     * ids are skipped. Returns how many were newly unlocked.
     */
    static int awardRecipes(Object player, String... ids) {
        return unchecked("ServerPlayer.awardRecipes", () -> {
            Object recipes = Reflect.call(serverOf(player), "getRecipeManager");
            Class<?> identifier = Reflect.gameClass(player, "net.minecraft.resources.Identifier");
            Object registry = Reflect.gameClass(player, "net.minecraft.core.registries.Registries").getField("RECIPE").get(null);
            Class<?> resourceKey = Reflect.gameClass(player, "net.minecraft.resources.ResourceKey");
            List<Object> holders = new ArrayList<>();
            for (String id : ids == null ? new String[0] : ids) {
                Object parsed = id == null ? null : Reflect.call(identifier, "tryParse", id);
                if (parsed != null) {
                    Optional<?> holder = (Optional<?>) Reflect.call(recipes, "byKey", Reflect.call(resourceKey, "create", registry, parsed));
                    holder.ifPresent(holders::add);
                }
            }
            return holders.isEmpty() ? 0 : (Integer) Reflect.call(player, "awardRecipes", holders);
        });
    }

    static Object serverOf(Object entity) {
        return unchecked("ServerLevel.getServer", () -> Reflect.call(Reflect.call(entity, "level"), "getServer"));
    }

    static boolean teleport(Object player, Location to) {
        Optional<Object> level = level(serverOf(player), to.dimension());
        if (level.isEmpty()) {
            return false;
        }
        return unchecked("ServerPlayer.teleportTo", () -> (Boolean) Reflect.call(player, "teleportTo", level.get(),
                to.x(), to.y(), to.z(), Set.of(), to.yaw(), to.pitch(), false));
    }

    // ---- entity handles (EntityHandle, Server.entity / entitiesNear / spawn) ----

    /** A live entity in any dimension by uuid ({@code ServerLevel.getEntityInAnyDimension}); null if none. */
    static Object entityByUuid(Object server, UUID uuid) {
        return unchecked("ServerLevel.getEntityInAnyDimension", () -> {
            for (Object level : (Iterable<?>) Reflect.call(server, "getAllLevels")) {
                Object e = Reflect.call(level, "getEntityInAnyDimension", uuid);
                if (e != null) {
                    return e;
                }
            }
            return null;
        });
    }

    /** Entities inside the sphere of {@code radius} around the location ({@code EntityGetter.getEntities(Entity, AABB)}). */
    static List<Object> entitiesNear(Object server, Location c, double radius) {
        Optional<Object> level = level(server, c.dimension());
        if (level.isEmpty() || radius < 0) {
            return List.of();
        }
        return unchecked("EntityGetter.getEntities", () -> {
            Object box = Reflect.create(Reflect.gameClass(server, "net.minecraft.world.phys.AABB"),
                    c.x() - radius, c.y() - radius, c.z() - radius, c.x() + radius, c.y() + radius, c.z() + radius);
            List<Object> found = new ArrayList<>();
            for (Object e : (List<?>) Reflect.call(level.get(), "getEntities", (Object) null, box)) {
                double dx = (Double) Reflect.call(e, "getX") - c.x();
                double dy = (Double) Reflect.call(e, "getY") - c.y();
                double dz = (Double) Reflect.call(e, "getZ") - c.z();
                if (dx * dx + dy * dy + dz * dz <= radius * radius) {
                    found.add(e);
                }
            }
            return found;
        });
    }

    /** Creates and adds an entity ({@code EntityType.create(Level, EntitySpawnReason)}, {@code snapTo}, {@code addFreshEntity}); null if it did not spawn. */
    static Object spawnEntity(Object server, String typeId, Location at) {
        Optional<Object> level = level(server, at.dimension());
        if (level.isEmpty()) {
            return null;
        }
        return unchecked("EntityType.create", () -> {
            Object id = Reflect.call(Reflect.gameClass(server, "net.minecraft.resources.Identifier"), "tryParse", typeId);
            if (id == null) {
                return null;
            }
            Object registry = Reflect.gameClass(server, "net.minecraft.core.registries.BuiltInRegistries")
                    .getField("ENTITY_TYPE").get(null);
            Optional<?> type = (Optional<?>) Reflect.call(registry, "getOptional", id);
            if (type.isEmpty()) {
                return null;
            }
            Object reason = Reflect.gameClass(server, "net.minecraft.world.entity.EntitySpawnReason")
                    .getField("COMMAND").get(null);
            Object entity = Reflect.call(type.get(), "create", level.get(), reason);
            if (entity == null) {
                return null;
            }
            Reflect.call(entity, "snapTo", at.x(), at.y(), at.z(), at.yaw(), at.pitch());
            return (Boolean) Reflect.call(level.get(), "addFreshEntity", entity) ? entity : null;
        });
    }

    static Object text(Object gameObject, String message) {
        return unchecked("Component.literal", () ->
                Reflect.call(Reflect.gameClass(gameObject, "net.minecraft.network.chat.Component"), "literal", message));
    }

    static void sendSystem(Object player, String message, boolean actionBar) {
        unchecked("ServerPlayer.sendSystemMessage", () ->
                Reflect.call(player, "sendSystemMessage", text(player, message), actionBar));
    }

    static void sendComponent(Object player, Object component) {
        unchecked("ServerPlayer.sendSystemMessage", () -> Reflect.call(player, "sendSystemMessage", component, false));
    }

    static void broadcastComponent(Object server, Object component) {
        unchecked("PlayerList.broadcastSystemMessage", () ->
                Reflect.call(Reflect.call(server, "getPlayerList"), "broadcastSystemMessage", component, false));
    }

    static void sendTitle(Object player, String title, String subtitle) {
        unchecked("title packets", () -> {
            Object connection = player.getClass().getField("connection").get(player);
            String p = "net.minecraft.network.protocol.game.";
            // fade in 10, stay 70, fade out 20 ticks: the game's own /title defaults
            Reflect.call(connection, "send", Reflect.create(Reflect.gameClass(player, p + "ClientboundSetTitlesAnimationPacket"), 10, 70, 20));
            if (subtitle != null && !subtitle.isEmpty()) {
                Reflect.call(connection, "send", Reflect.create(Reflect.gameClass(player, p + "ClientboundSetSubtitleTextPacket"), text(player, subtitle)));
            }
            return Reflect.call(connection, "send", Reflect.create(Reflect.gameClass(player, p + "ClientboundSetTitleTextPacket"), text(player, title)));
        });
    }

    /**
     * The highest operator level whose game check passes for a player or a command source: the game's
     * own {@code Commands.hasPermission(LEVEL_x)} predicates, the same ones commands use. Fails
     * closed: if the check is unavailable, the answer is 0 (no operator rights), with a log line.
     */
    static int permissionLevel(Object subject) {
        try {
            return permissionLevelOrThrow(subject);
        } catch (IllegalStateException e) {
            ModLoader.log("permission check unavailable, treating " + subject.getClass().getSimpleName()
                    + " as level 0: " + e.getMessage());
            return 0;
        }
    }

    @SuppressWarnings("unchecked")
    private static int permissionLevelOrThrow(Object player) {
        return unchecked("Commands.hasPermission", () -> {
            // The predicate tests a command source; a player gets one from createCommandSourceStack().
            Object subject = Reflect.gameClass(player, "net.minecraft.commands.CommandSourceStack").isInstance(player)
                    ? player : Reflect.call(player, "createCommandSourceStack");
            Class<?> commands = Reflect.gameClass(subject, "net.minecraft.commands.Commands");
            for (int level = LEVELS.length - 1; level > 0; level--) {
                Object check = levelCheck(commands, level);
                if (((Predicate<Object>) Reflect.call(commands, "hasPermission", check)).test(subject)) {
                    return level;
                }
            }
            return 0;
        });
    }

    private static final String[] LEVEL_PERMISSIONS = {null, "COMMANDS_MODERATOR", "COMMANDS_GAMEMASTER", "COMMANDS_ADMIN", "COMMANDS_OWNER"};

    /**
     * The game's {@code PermissionCheck} for an operator level 0..4. 26.3 keeps them as
     * {@code Commands.LEVEL_*}; 26.4 removed those fields, so they are built the way 26.3's static
     * initializer does: {@code PermissionCheck$AlwaysPass.INSTANCE} and {@code new PermissionCheck$Require(Permissions.COMMANDS_*)}.
     */
    static Object levelCheck(Class<?> commands, int level) throws ReflectiveOperationException {
        try {
            return commands.getField(LEVELS[level]).get(null);
        } catch (NoSuchFieldException e) {
            ClassLoader game = commands.getClassLoader();
            String p = "net.minecraft.server.permissions.";
            if (level == 0) {
                return Class.forName(p + "PermissionCheck$AlwaysPass", false, game).getField("INSTANCE").get(null);
            }
            Class<?> permission = Class.forName(p + "Permission", false, game);
            Object perm = Class.forName(p + "Permissions", false, game).getField(LEVEL_PERMISSIONS[level]).get(null);
            return Class.forName(p + "PermissionCheck$Require", false, game).getConstructor(permission).newInstance(perm);
        }
    }

    static List<Object> players(Object server) {
        return unchecked("PlayerList.getPlayers", () ->
                new ArrayList<Object>((List<?>) Reflect.call(Reflect.call(server, "getPlayerList"), "getPlayers")));
    }

    static Object player(Object server, UUID uuid) {
        return unchecked("PlayerList.getPlayer", () -> Reflect.call(Reflect.call(server, "getPlayerList"), "getPlayer", uuid));
    }

    static Object playerByName(Object server, String name) {
        return unchecked("PlayerList.getPlayerByName", () ->
                Reflect.call(Reflect.call(server, "getPlayerList"), "getPlayerByName", name));
    }

    static void broadcast(Object server, String message) {
        unchecked("PlayerList.broadcastSystemMessage", () ->
                Reflect.call(Reflect.call(server, "getPlayerList"), "broadcastSystemMessage", text(server, message), false));
    }

    static Optional<String> blockAt(Object server, Location at) {
        Optional<Object> level = level(server, at.dimension());
        if (level.isEmpty()) {
            return Optional.empty();
        }
        return unchecked("block lookup", () -> {
            var p = at.blockPos();
            Object pos = Reflect.create(Reflect.gameClass(server, "net.minecraft.core.BlockPos"), p.x(), p.y(), p.z());
            Object block = Reflect.call(Reflect.call(level.get(), "getBlockState", pos), "getBlock");
            Object registry = Reflect.gameClass(server, "net.minecraft.core.registries.BuiltInRegistries").getField("BLOCK").get(null);
            return Optional.of(String.valueOf(Reflect.call(registry, "getKey", block)));
        });
    }

    /** The block id at a {@code BlockHitResult}'s position in a level ({@code Level.getBlockState(BlockPos)} etc.). */
    static String blockId(Object level, Object hitResult) {
        return unchecked("block lookup", () -> blockIdAt(level, Reflect.call(hitResult, "getBlockPos")));
    }

    /** The block id at a game {@code BlockPos} in a level. */
    static String blockIdAt(Object level, Object gamePos) {
        return unchecked("block lookup", () -> {
            Object block = Reflect.call(Reflect.call(level, "getBlockState", gamePos), "getBlock");
            Object registry = Reflect.gameClass(level, "net.minecraft.core.registries.BuiltInRegistries").getField("BLOCK").get(null);
            return String.valueOf(Reflect.call(registry, "getKey", block));
        });
    }

    /** {@code AbstractContainerMenu.getType()} looked up in {@code BuiltInRegistries.MENU}: {@code minecraft:generic_9x3}. */
    static String menuTypeId(Object menu) {
        return unchecked("menu type id", () -> {
            Object registry = Reflect.gameClass(menu, "net.minecraft.core.registries.BuiltInRegistries").getField("MENU").get(null);
            return String.valueOf(Reflect.call(registry, "getKey", Reflect.call(menu, "getType")));
        });
    }

    // ---- entities, damage, items. 26.3 names (javap): Entity.getType(), EntityType.getKey(EntityType)
    // (static, returns Identifier), DamageSource.typeHolder()/getMsgId()/getEntity(), Holder.unwrapKey(),
    // ResourceKey.identifier(), LivingEntity.getCombatTracker(), CombatTracker.getDeathMessage(),
    // Component.getString(), ItemStack.getItem()/getCount()/isEmpty()/shrink(int)/getMaxStackSize(),
    // DataComponentHolder.get(DataComponentType), DataComponents.CUSTOM_DATA, CustomData.copyTag(), CompoundTag.getString(String),
    // BuiltInRegistries.ITEM, Registry.getKey/getValue(Identifier)/containsKey(Identifier), Identifier.parse,
    // new ItemStack(ItemLike, int), Player.getInventory(), Inventory.add(ItemStack)/getNonEquipmentItems()/
    // setChanged(), Player.getMainHandItem()/getItemInHand(InteractionHand), Entity.spawnAtLocation(ServerLevel, ItemStack).

    /** Only {@code Player} declares {@code getInventory()} (javap; not on Entity or LivingEntity), so it tells players from other entities. */
    static boolean isServerPlayer(Object entity) {
        try {
            entity.getClass().getMethod("getInventory");
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** {@code EntityType.getKey(type)}; if the game class is not there (tests), the type's own text. */
    static String entityTypeId(Object entity) {
        return unchecked("EntityType.getKey", () -> {
            Object type = Reflect.call(entity, "getType");
            try {
                return String.valueOf(Reflect.call(
                        Reflect.gameClass(entity, "net.minecraft.world.entity.EntityType"), "getKey", type));
            } catch (ClassNotFoundException e) {
                return String.valueOf(type);
            }
        });
    }

    /** The damage type id ({@code minecraft:generic}); falls back to the message id ({@code generic}). */
    static String damageTypeId(Object source) {
        try {
            Object key = ((Optional<?>) Reflect.call(Reflect.call(source, "typeHolder"), "unwrapKey")).orElse(null);
            if (key != null) {
                return String.valueOf(Reflect.call(key, "identifier"));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // fall through to the message id
        }
        return unchecked("DamageSource.getMsgId", () -> String.valueOf(Reflect.call(source, "getMsgId")));
    }

    static String deathMessage(Object player) {
        return unchecked("CombatTracker.getDeathMessage", () -> String.valueOf(
                Reflect.call(Reflect.call(Reflect.call(player, "getCombatTracker"), "getDeathMessage"), "getString")));
    }

    static String itemId(Object stack) {
        return unchecked("item id", () -> String.valueOf(Reflect.call(itemRegistry(stack), "getKey", Reflect.call(stack, "getItem"))));
    }

    private static Object itemRegistry(Object gameObject) throws ReflectiveOperationException {
        return Reflect.gameClass(gameObject, "net.minecraft.core.registries.BuiltInRegistries").getField("ITEM").get(null);
    }

    /** The {@code arbor_id} string in the stack's {@code minecraft:custom_data}, if any. */
    static Optional<String> arborId(Object stack, String key) {
        return unchecked("custom_data component", () -> {
            Object type = Reflect.gameClass(stack, "net.minecraft.core.component.DataComponents").getField("CUSTOM_DATA").get(null);
            Object data = Reflect.call(stack, "get", type);
            if (data == null) {
                return Optional.empty();
            }
            Object value = Reflect.call(Reflect.call(data, "copyTag"), "getString", key);
            return value instanceof Optional<?> o ? o.map(String::valueOf) : Optional.empty();
        });
    }

    static dev.danielstephenson.arbor.api.ItemView itemView(Object stack) {
        boolean empty = (Boolean) unchecked("ItemStack.isEmpty", () -> Reflect.call(stack, "isEmpty"));
        if (empty) {
            return new dev.danielstephenson.arbor.api.ItemView("minecraft:air", 0, Optional.empty());
        }
        int count = (Integer) unchecked("ItemStack.getCount", () -> Reflect.call(stack, "getCount"));
        return new dev.danielstephenson.arbor.api.ItemView(itemId(stack), count,
                arborId(stack, dev.danielstephenson.arbor.api.ItemView.ARBOR_ID_KEY));
    }

    static Object itemInHand(Object player, Object hand) {
        return unchecked("getItemInHand", () -> Reflect.call(player, "getItemInHand", hand));
    }

    static Object mainHandItem(Object player) {
        return unchecked("getMainHandItem", () -> Reflect.call(player, "getMainHandItem"));
    }

    /** Items to the inventory, the rest at the player's feet. */
    static void give(Object player, String itemId, int count) {
        if (count < 1) {
            throw new IllegalArgumentException("count must be at least 1: " + count);
        }
        Object item = unchecked("item lookup", () -> {
            Object id = Reflect.call(Reflect.gameClass(player, "net.minecraft.resources.Identifier"), "tryParse", itemId);
            Object registry = itemRegistry(player);
            return id == null || !(Boolean) Reflect.call(registry, "containsKey", id) ? null : Reflect.call(registry, "getValue", id);
        });
        if (item == null) {
            throw new IllegalArgumentException("unknown item id: " + itemId);
        }
        unchecked("give", () -> {
            Class<?> stackClass = Reflect.gameClass(player, "net.minecraft.world.item.ItemStack");
            Object inventory = Reflect.call(player, "getInventory");
            int remaining = count;
            while (remaining > 0) {
                Object stack = Reflect.create(stackClass, item, 1);
                int chunk = Math.min(remaining, (Integer) Reflect.call(stack, "getMaxStackSize"));
                Reflect.call(stack, "setCount", chunk);
                remaining -= chunk;
                Reflect.call(inventory, "add", stack);
                if (!(Boolean) Reflect.call(stack, "isEmpty")) {
                    Reflect.call(player, "spawnAtLocation", Reflect.call(player, "level"), stack);
                }
            }
            return null;
        });
    }

    /** Removes up to {@code count} of the item from the 36 main inventory slots; returns how many. */
    static int take(Object player, String itemId, int count) {
        return takeMatching(player, count, stack -> itemId(stack).equals(itemId));
    }

    /**
     * Removes up to {@code count} items whose {@code arbor_id} equals {@code arborId} (whatever their vanilla
     * stand-in is); stacks without that arbor_id are never touched.
     */
    static int takeArbor(Object player, String arborId, int count) {
        return takeMatching(player, count, stack -> hasArborId(stack, arborId));
    }

    /** How many items with this {@code arbor_id} are in the 36 main inventory slots. */
    static int countArbor(Object player, String arborId) {
        return unchecked("countArbor", () -> {
            int total = 0;
            for (Object stack : (Iterable<?>) Reflect.call(Reflect.call(player, "getInventory"), "getNonEquipmentItems")) {
                if (!(Boolean) Reflect.call(stack, "isEmpty") && hasArborId(stack, arborId)) {
                    total += (Integer) Reflect.call(stack, "getCount");
                }
            }
            return total;
        });
    }

    /** Removes up to {@code count} from the main-hand stack; returns how many. */
    static int shrinkHeld(Object player, int count) {
        if (count < 1) {
            return 0;
        }
        return unchecked("shrinkHeld", () -> {
            Object stack = Reflect.call(player, "getMainHandItem");
            if ((Boolean) Reflect.call(stack, "isEmpty")) {
                return 0;
            }
            int n = Math.min(count, (Integer) Reflect.call(stack, "getCount"));
            Reflect.call(stack, "shrink", n);
            Reflect.call(Reflect.call(player, "getInventory"), "setChanged");
            return n;
        });
    }

    /** The occupied stacks of the 36 main slots, each as a view carrying its slot index. */
    static java.util.List<dev.danielstephenson.arbor.api.ItemView> inventory(Object player) {
        return unchecked("inventory", () -> {
            java.util.List<dev.danielstephenson.arbor.api.ItemView> out = new java.util.ArrayList<>();
            int slot = 0;
            for (Object stack : (Iterable<?>) Reflect.call(Reflect.call(player, "getInventory"), "getNonEquipmentItems")) {
                if (slot < 36 && !(Boolean) Reflect.call(stack, "isEmpty")) {
                    dev.danielstephenson.arbor.api.ItemView v = itemView(stack);
                    out.add(new dev.danielstephenson.arbor.api.ItemView(v.id(), v.count(), v.arborId(), slot));
                }
                slot++;
            }
            return out;
        });
    }

    /** Removes up to {@code count} from one main slot (0-35); returns how many. */
    static int shrinkSlot(Object player, int slot, int count) {
        if (slot < 0 || slot > 35) {
            throw new IllegalArgumentException("slot must be 0-35: " + slot);
        }
        if (count < 1) {
            return 0;
        }
        return unchecked("shrinkSlot", () -> {
            Object inventory = Reflect.call(player, "getInventory");
            Object stack = Reflect.call(Reflect.call(inventory, "getNonEquipmentItems"), "get", slot);
            if ((Boolean) Reflect.call(stack, "isEmpty")) {
                return 0;
            }
            int n = Math.min(count, (Integer) Reflect.call(stack, "getCount"));
            Reflect.call(stack, "shrink", n);
            Reflect.call(inventory, "setChanged");
            return n;
        });
    }

    private static boolean hasArborId(Object stack, String arborId) {
        return arborId.equals(arborId(stack, dev.danielstephenson.arbor.api.ItemView.ARBOR_ID_KEY).orElse(null));
    }

    private static int takeMatching(Object player, int count, java.util.function.Predicate<Object> matches) {
        if (count < 1) {
            return 0;
        }
        return unchecked("take", () -> {
            Object inventory = Reflect.call(player, "getInventory");
            int taken = 0;
            for (Object stack : (Iterable<?>) Reflect.call(inventory, "getNonEquipmentItems")) {
                if (taken >= count) {
                    break;
                }
                if ((Boolean) Reflect.call(stack, "isEmpty") || !matches.test(stack)) {
                    continue;
                }
                int n = Math.min(count - taken, (Integer) Reflect.call(stack, "getCount"));
                Reflect.call(stack, "shrink", n);
                taken += n;
            }
            if (taken > 0) {
                Reflect.call(inventory, "setChanged");
            }
            return taken;
        });
    }

    /**
     * The id of a player who has joined before, from the server's user cache (case-insensitive), or empty.
     * Online players are found first through the player list.
     */
    static java.util.Optional<java.util.UUID> knownPlayerId(Object server, String name) {
        if (name == null || name.isBlank()) {
            return java.util.Optional.empty();
        }
        Object online = playerByName(server, name);
        if (online != null) {
            return java.util.Optional.of(uuid(online));
        }
        // UserNameToIdResolver.get(String) asks Mojang on a miss, so the cache's own name map is read instead.
        return unchecked("CachedUserNameToIdResolver.profilesByName", () -> {
            Object cache = Reflect.call(Reflect.call(server, "services"), "nameToIdCache");
            java.lang.reflect.Field field = cache.getClass().getDeclaredField("profilesByName");
            field.setAccessible(true);
            Object info = ((java.util.Map<?, ?>) field.get(cache)).get(name.toLowerCase(java.util.Locale.ROOT));
            if (info == null) {
                return java.util.Optional.<java.util.UUID>empty();
            }
            java.lang.reflect.Method accessor = info.getClass().getDeclaredMethod("nameAndId");
            accessor.setAccessible(true);
            Object nameAndId = accessor.invoke(info);
            java.lang.reflect.Method id = nameAndId.getClass().getDeclaredMethod("id");
            return java.util.Optional.of((java.util.UUID) id.invoke(nameAndId));
        });
    }

    /** The names in the server's user cache (as spelled there), online or not; empty if the cache cannot be read. */
    static java.util.List<String> knownPlayerNames(Object server) {
        java.util.List<String> names = unchecked("CachedUserNameToIdResolver.profilesByName", () -> {
            Object cache = Reflect.call(Reflect.call(server, "services"), "nameToIdCache");
            java.lang.reflect.Field field = cache.getClass().getDeclaredField("profilesByName");
            field.setAccessible(true);
            java.util.List<String> out = new java.util.ArrayList<>();
            // copy first: the game's server thread owns this map
            for (Object info : new java.util.ArrayList<>(((java.util.Map<?, ?>) field.get(cache)).values())) {
                java.lang.reflect.Method accessor = info.getClass().getDeclaredMethod("nameAndId");
                accessor.setAccessible(true);
                Object nameAndId = accessor.invoke(info);
                java.lang.reflect.Method name = nameAndId.getClass().getDeclaredMethod("name");
                out.add((String) name.invoke(nameAndId));
            }
            return out;
        });
        return names == null ? java.util.List.of() : names;
    }
}
