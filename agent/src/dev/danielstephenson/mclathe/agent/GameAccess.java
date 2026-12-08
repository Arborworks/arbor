package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Location;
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

    static Object text(Object gameObject, String message) {
        return unchecked("Component.literal", () ->
                Reflect.call(Reflect.gameClass(gameObject, "net.minecraft.network.chat.Component"), "literal", message));
    }

    static void sendSystem(Object player, String message, boolean actionBar) {
        unchecked("ServerPlayer.sendSystemMessage", () ->
                Reflect.call(player, "sendSystemMessage", text(player, message), actionBar));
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
                Object check = commands.getField(LEVELS[level]).get(null);
                if (((Predicate<Object>) Reflect.call(commands, "hasPermission", check)).test(subject)) {
                    return level;
                }
            }
            return 0;
        });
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
}
