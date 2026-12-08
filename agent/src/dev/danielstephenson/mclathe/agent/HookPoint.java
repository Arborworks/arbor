package dev.danielstephenson.mclathe.agent;

import java.util.List;

/**
 * One place in game code where a call to {@code LatheBridge} is injected. Names and descriptors were
 * read with {@code javap} from the 26.3 server and client jars (unobfuscated); see docs/hooks.md.
 *
 * @param owner internal class name
 * @param method method name
 * @param descriptor method descriptor
 * @param at where in the method to inject
 * @param event event name passed to the bridge
 * @param subjectSlot local variable slot passed as the first subject (0 = this)
 * @param secondSlot local variable slot passed as the second subject, or {@link #NONE}
 * @param call for {@link At#BEFORE_CALL}: the name of the method whose invocations the hook goes before;
 *             for {@link At#CANCEL_ENTRY} on a method returning an object: the static field returned
 *             when cancelled, as {@code owner.NAME:descriptor}
 */
public record HookPoint(String owner, String method, String descriptor, At at, String event,
                        int subjectSlot, int secondSlot, String call) {

    public static final int NONE = -1;

    public enum At {
        /** First instruction of the method. */
        ENTRY,
        /** Before every {@code return} of a void method. */
        VOID_RETURN,
        /** Before every {@code ireturn} of a boolean method; fires only when it returns true. */
        TRUE_RETURN,
        /**
         * Method entry, cancellable: {@code if (LatheBridge.cancel(event, a, b)) return <default>;}
         * where the default is nothing for a void method, false/0 for boolean/int methods, and for a
         * method returning an object the static field named in {@link HookPoint#call()}.
         * Runs before any ENTRY hook of the same method.
         */
        CANCEL_ENTRY,
        /** Before every invocation of the method named {@link HookPoint#call()} inside this method. */
        BEFORE_CALL
    }

    HookPoint(String owner, String method, String descriptor, At at, String event, int subjectSlot) {
        this(owner, method, descriptor, at, event, subjectSlot, NONE, null);
    }

    HookPoint(String owner, String method, String descriptor, At at, String event, int subjectSlot, int secondSlot) {
        this(owner, method, descriptor, at, event, subjectSlot, secondSlot, null);
    }

    // Server events
    public static final String SERVER_STARTED = "server_started";
    public static final String SERVER_TICK = "server_tick";
    public static final String PLAYER_JOINED = "player_joined";
    public static final String SERVER_STOPPING = "server_stopping";
    public static final String BLOCK_USE = "block_use";
    public static final String BLOCK_BREAK = "block_break";
    public static final String CHAT_MESSAGE = "chat_message";
    /** Cancellable: before a player breaks a block. */
    public static final String BEFORE_BLOCK_BREAK = "before_block_break";
    /** Cancellable: before a player's chat message is broadcast. */
    public static final String BEFORE_CHAT = "before_chat";
    /** Before {@code PlayerList.remove}: a player is leaving. */
    public static final String PLAYER_LEFT = "player_left";
    /** Cancellable: before a player places a block from an item. */
    public static final String BEFORE_BLOCK_PLACE = "before_block_place";
    /** Internal: a new command tree exists (server start and /reload); the agent registers commands. */
    public static final String COMMANDS_CREATED = "commands_created";

    // Client events
    public static final String CLIENT_STARTED = "client_started";
    public static final String TITLE_SCREEN = "title_screen";
    public static final String CLIENT_TICK = "client_tick";
    public static final String CLIENT_STOPPING = "client_stopping";
    public static final String HUD_TEXT = "hud_text";

    private static final String GAME_MODE = "net/minecraft/server/level/ServerPlayerGameMode";

    /** The hook table for Minecraft Java Edition 26.3, dedicated server. */
    public static final List<HookPoint> SERVER_26_3 = List.of(
            new HookPoint("net/minecraft/server/dedicated/DedicatedServer", "initServer", "()Z",
                    At.TRUE_RETURN, SERVER_STARTED, 0),
            new HookPoint("net/minecraft/server/MinecraftServer", "tickServer",
                    "(Ljava/util/function/BooleanSupplier;)V", At.ENTRY, SERVER_TICK, 0),
            new HookPoint("net/minecraft/server/players/PlayerList", "placeNewPlayer",
                    "(Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;"
                            + "Lnet/minecraft/server/network/CommonListenerCookie;)V",
                    At.VOID_RETURN, PLAYER_JOINED, 2),
            new HookPoint("net/minecraft/server/MinecraftServer", "stopServer", "()V",
                    At.ENTRY, SERVER_STOPPING, 0),
            // useItemOn(ServerPlayer player=1, Level, ItemStack, InteractionHand, BlockHitResult hit=5)
            new HookPoint(GAME_MODE, "useItemOn",
                    "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;",
                    At.ENTRY, BLOCK_USE, 1, 5),
            // destroyBlock(BlockPos pos=1): returning false at entry is the game's own refusal path (its
            // first check, canDestroyBlock, does `iconst_0; ireturn` before any change); the caller
            // destroyAndAck then sends a ClientboundBlockUpdatePacket with the real block (resync).
            new HookPoint(GAME_MODE, "destroyBlock", "(Lnet/minecraft/core/BlockPos;)Z",
                    At.CANCEL_ENTRY, BEFORE_BLOCK_BREAK, 0, 1),
            // destroyBlock(BlockPos pos=1) returns true when the block was removed; slot 1 is never reassigned
            new HookPoint(GAME_MODE, "destroyBlock", "(Lnet/minecraft/core/BlockPos;)Z",
                    At.TRUE_RETURN, BLOCK_BREAK, 0, 1),
            // broadcastChatMessage(PlayerChatMessage=1): the validated message, on the server thread.
            // Cancel = plain return before PlayerList.broadcastChatMessage (nobody gets it) and
            // detectChatRateSpam; the signed-chat chain was already advanced by handleChat.
            new HookPoint("net/minecraft/server/network/ServerGamePacketListenerImpl", "broadcastChatMessage",
                    "(Lnet/minecraft/network/chat/PlayerChatMessage;)V", At.CANCEL_ENTRY, BEFORE_CHAT, 0, 1),
            new HookPoint("net/minecraft/server/network/ServerGamePacketListenerImpl", "broadcastChatMessage",
                    "(Lnet/minecraft/network/chat/PlayerChatMessage;)V", At.ENTRY, CHAT_MESSAGE, 0, 1),
            // remove(ServerPlayer=1): called when a player's connection closes (quit, kick, server stop),
            // before the player is taken out of the level and the player list.
            new HookPoint("net/minecraft/server/players/PlayerList", "remove",
                    "(Lnet/minecraft/server/level/ServerPlayer;)V", At.ENTRY, PLAYER_LEFT, 1),
            // BlockItem.place(BlockPlaceContext=1): the only place() in the item classes (no subclass
            // overrides it in 26.3). Cancel = return InteractionResult.FAIL at entry, the value place()
            // itself returns when it cannot place (before any change; the item is not used up).
            new HookPoint("net/minecraft/world/item/BlockItem", "place",
                    "(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;",
                    At.CANCEL_ENTRY, BEFORE_BLOCK_PLACE, 0, 1,
                    "net/minecraft/world/InteractionResult.FAIL:Lnet/minecraft/world/InteractionResult$Fail;"),
            new HookPoint("net/minecraft/commands/Commands", "<init>",
                    "(Lnet/minecraft/commands/Commands$CommandSelection;Lnet/minecraft/commands/CommandBuildContext;)V",
                    At.VOID_RETURN, COMMANDS_CREATED, 0));

    /** The hook table for Minecraft Java Edition 26.3, client. */
    public static final List<HookPoint> CLIENT_26_3 = List.of(
            new HookPoint("net/minecraft/client/Minecraft", "onGameLoadFinished",
                    "(Lnet/minecraft/client/GameLoadCookie;)V", At.ENTRY, CLIENT_STARTED, 0),
            new HookPoint("net/minecraft/client/gui/screens/TitleScreen", "init", "()V",
                    At.ENTRY, TITLE_SCREEN, 0),
            new HookPoint("net/minecraft/client/Minecraft", "tick", "()V", At.ENTRY, CLIENT_TICK, 0),
            new HookPoint("net/minecraft/client/Minecraft", "stop", "()V", At.ENTRY, CLIENT_STOPPING, 0),
            // Hud.extractRenderState(GuiGraphicsExtractor=1, DeltaTracker=2): before its call to
            // extractChat, which only runs when the HUD is not hidden (F1) and not on the level
            // loading screen; hotbar/effects/boss bar are already in, chat and tab list come after.
            new HookPoint("net/minecraft/client/gui/Hud", "extractRenderState",
                    "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
                    At.BEFORE_CALL, HUD_TEXT, 0, 1, "extractChat"));
}
