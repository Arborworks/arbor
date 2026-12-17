package dev.danielstephenson.arbor.agent;

import java.util.List;

/**
 * One place in game code where a call to {@code ArborBridge} is injected. Names and descriptors were
 * read with {@code javap} from the 26.3 server and client jars (unobfuscated); see docs/hooks.md.
 *
 * @param owner internal class name
 * @param method method name
 * @param descriptor method descriptor
 * @param at where in the method to inject
 * @param event event name passed to the bridge
 * @param subjectSlot local variable slot passed as the first subject (0 = this)
 * @param secondSlot local variable slot passed as the second subject, or {@link #NONE}
 * @param call for {@link At#BEFORE_CALL}: the method whose invocations the hook goes before, by name on the
 *             hooked class or as {@code owner/internal/Name.method} on another class;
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
         * Method entry, cancellable: {@code if (ArborBridge.cancel(event, a, b)) return <default>;}
         * where the default is nothing for a void method, false/0 for boolean/int methods, and for a
         * method returning an object the static field named in {@link HookPoint#call()}.
         * Runs before any ENTRY hook of the same method.
         */
        CANCEL_ENTRY,
        /** Before every invocation of the method named {@link HookPoint#call()} inside this method. */
        BEFORE_CALL,
        /**
         * Like CANCEL_ENTRY, plus a float parameter: {@link HookPoint#call()} holds its local slot
         * (e.g. {@code "3"}); the bridge gets the second subject as {@code Object[] {second, Float}}.
         * For methods returning boolean/int/void only.
         */
        CANCEL_ENTRY_FLOAT,
        /**
         * Before every {@code areturn}: {@code fire(event, <the returned object>, <secondSlot or null>)}.
         * The returned object stays on the stack.
         */
        OBJECT_RETURN,
        /**
         * Like CANCEL_ENTRY, with any number of extra local variables: {@link HookPoint#call()} is
         * {@code "<slot>,<slot>,...;<return field>"} (the field as in CANCEL_ENTRY, for an object method;
         * the part before {@code ;} may stay empty). The bridge gets the second subject as
         * {@code Object[]} of those locals, in order (an {@code int}/{@code float} slot is not supported).
         */
        CANCEL_ENTRY_SLOTS,
        /**
         * Right after the n-th {@code invokedynamic} of the method ({@link HookPoint#call()} is {@code "<n>"},
         * counted from 0), which must push a {@code java.util.function.Function}: the function is replaced by
         * {@code ArborBridge.wrapFunction(function, event)} (the agent may hand back a wrapper; with no
         * answer the original stays). Used on the record codecs' field getters.
         */
        WRAP_INDY,
        /**
         * At method entry (also in a constructor, before its {@code this(...)}/{@code super(...)} call):
         * the listed argument slots are put in an {@code Object[]}, {@code ArborBridge.rewriteArgs(event, array)}
         * may change its elements, and they are stored back (checkcast to the listed type).
         * {@link HookPoint#call()} is {@code "<slot>:<internal class name>,..."}; reference slots only.
         */
        REWRITE_ARGS,
        /**
         * After every invocation of a method that returns an {@code int} or {@code boolean} inside this method:
         * {@code result = ArborBridge.gate(result, event, subject, Object[] {slots})}; a cancel turns the result
         * into 0. {@link HookPoint#call()} is {@code "<owner>.<method>[:<descriptor>]#<slot>,<slot>,..."}
         * (reference slots only, read when the call returned).
         */
        GATE_CALL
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
    /** A player died ({@code ServerPlayer.die}). */
    public static final String PLAYER_DEATH = "player_death";
    /** A player respawned after dying (new ServerPlayer from {@code PlayerList.respawn}, reason KILLED). */
    public static final String PLAYER_RESPAWN = "player_respawn";
    /** Cancellable: a living entity is about to take damage. */
    public static final String BEFORE_ENTITY_DAMAGE = "before_entity_damage";
    /** A non-player living entity died. */
    public static final String ENTITY_DEATH = "entity_death";
    /** A non-player entity became tracked in a loaded chunk ({@code ServerLevel$EntityCallbacks.onTrackingStart}). */
    public static final String ENTITY_LOAD = "entity_load";
    /** A non-player entity stopped being tracked: unload, removal or dimension change ({@code onTrackingEnd}). */
    public static final String ENTITY_UNLOAD = "entity_unload";
    /** A non-player entity was removed for good ({@code onDestroyed}: killed or discarded, not unloaded). */
    public static final String ENTITY_REMOVE = "entity_remove";
    /** Cancellable: a player is about to use the item in a hand. */
    public static final String BEFORE_ITEM_USE = "before_item_use";
    /** A player interacts with an entity. */
    public static final String ENTITY_INTERACT = "entity_interact";
    /** Cancellable: a player right-clicks an entity ({@code Player.interactOn}), before the entity or the item reacts. */
    public static final String BEFORE_ENTITY_INTERACT = "before_entity_interact";
    /** Cancellable: a client answers a dialog ({@code handleCustomClickAction}, on the network thread), before the game logs it. */
    public static final String CUSTOM_CLICK = "custom_click";
    /** REWRITE_ARGS: the chat decorator's result is about to become the message's unsigned content. */
    public static final String CHAT_FORMAT = "chat_format";
    /** Cancellable: an entity is about to ride another ({@code Entity.startRiding(Entity)}, not forced rides). */
    public static final String BEFORE_MOUNT = "before_mount";
    /** Cancellable: two animals are about to breed ({@code Animal.spawnChildFromBreeding}), before the baby exists. */
    public static final String BEFORE_BREED = "before_breed";
    /** Two animals bred; the baby exists, before it is added ({@code Animal.finalizeSpawnChildFromBreeding}). */
    public static final String ENTITY_BRED = "entity_bred";
    /** Cancellable: a player right-clicks a block ({@code useItemOn}), before anything is used or placed. */
    public static final String BEFORE_BLOCK_INTERACT = "before_block_interact";
    /** Cancellable: an explosion is about to destroy blocks ({@code ServerExplosion.explode}, before the blocks go). */
    public static final String BEFORE_EXPLOSION = "before_explosion";
    /** Cancellable: a piston is about to move blocks (the structure resolver succeeded in {@code moveBlocks}). */
    public static final String BEFORE_PISTON_MOVE = "before_piston_move";
    /** Cancellable: fire is about to appear next to a flammable block ({@code FireBlock.tick}). */
    public static final String BEFORE_FIRE_IGNITE = "before_fire_ignite";
    /** Cancellable: fire is about to burn a block away ({@code FireBlock.checkBurnOut}). */
    public static final String BEFORE_FIRE_BURN = "before_fire_burn";
    /** Cancellable: a player is about to open a menu ({@code ServerPlayer.openMenu}). */
    public static final String BEFORE_CONTAINER_OPEN = "before_container_open";
    /** A menu was built and its screen packet sent, just before {@code initMenu}. */
    public static final String CONTAINER_OPEN = "container_open";
    /** A full world save finished ({@code DedicatedServer.saveAllChunks}, before its save-completed notification). */
    public static final String WORLD_SAVED = "world_saved";
    /** A player's advancement became done ({@code PlayerAdvancements.award}, before the rewards are granted). */
    public static final String ADVANCEMENT = "advancement";
    /** Internal, fired by the agent one tick after the last player left. */
    public static final String SERVER_EMPTY = "server_empty";
    /** Internal, fired by the agent from the server tick: players whose block position changed. */
    public static final String PLAYER_MOVED = "player_moved";
    /** Internal: a new command tree exists (server start and /reload); the agent registers commands. */
    public static final String COMMANDS_CREATED = "commands_created";
    /** Internal (A7): PackRepository.discoverAvailable's map of found packs; mod recipe packs are added to it. */
    public static final String PACKS_DISCOVERED = "packs_discovered";

    // Network (internal, both sides; see Networking)
    /** {@code DiscardedPayload} decoder, before it skips the payload bytes. */
    public static final String PAYLOAD_DECODED = "payload_decoded";
    /** {@code DiscardedPayload} encoder (writes nothing in vanilla). */
    public static final String PAYLOAD_ENCODE = "payload_encode";
    /** A custom payload reached the server's packet listener. */
    public static final String PAYLOAD_TO_SERVER = "payload_to_server";
    /** A custom payload reached the client's packet listener. */
    public static final String PAYLOAD_TO_CLIENT = "payload_to_client";

    // Client events
    public static final String CLIENT_STARTED = "client_started";
    public static final String TITLE_SCREEN = "title_screen";
    public static final String CLIENT_TICK = "client_tick";
    public static final String CLIENT_STOPPING = "client_stopping";
    public static final String HUD_TEXT = "hud_text";
    /** Internal: the client's {@code Options} is being built; the agent adds mod key mappings. */
    public static final String CLIENT_OPTIONS = "client_options";
    /** Internal: a {@code ClientLanguage} was built; the agent adds mod translations (key names). */
    public static final String CLIENT_LANGUAGE = "client_language";
    /** Internal: {@code TitleScreen.init} finished, its vanilla widgets exist; the agent adds the Mods button. */
    public static final String TITLE_SCREEN_BUILT = "title_screen_built";
    /** Internal: {@code PauseScreen.init} finished; the agent adds the Mods button. */
    public static final String PAUSE_SCREEN_BUILT = "pause_screen_built";
    /** Internal: {@code OptionsScreen.init} finished; the agent runs the screen-built listeners. */
    public static final String OPTIONS_SCREEN_BUILT = "options_screen_built";
    /** Internal (tree theme): {@code PackRepository.<init>} returned; the subject is the new repository. */
    public static final String PACK_REPOSITORY_BUILT = "pack_repository_built";
    /** Internal (tree theme): the title screen drew its panorama and is about to draw its widgets ({@code screen, extractor}). */
    public static final String TITLE_BACKDROP = "title_backdrop";
    /** Internal (tree theme): the title screen finished drawing ({@code screen, extractor}). */
    public static final String TITLE_DRAWN = "title_drawn";
    /** {@code ClientPacketListener.handleLogin} finished: the client joined a world or server. */
    public static final String JOIN_WORLD = "join_world";
    /** {@code Minecraft.disconnect}: the client left its world or server. */
    public static final String LEAVE_WORLD = "leave_world";
    /** An incoming chat or system message ({@code ChatComponent.addServerSystemMessage}/{@code addPlayerMessage}). */
    public static final String CHAT_RECEIVED = "chat_received";
    /** {@code Gui.setScreen}: the agent works out the opened and the closed screen. */
    public static final String SCREEN_CHANGED = "screen_changed";
    /** End of {@code ClientPacketListener.handleRespawn}; the agent fires only when the dimension differs. */
    public static final String DIMENSION_CHANGE = "dimension_change";
    /** End of {@code handlePlayerInfoUpdate}: players added to the tab list. */
    public static final String PLAYER_LIST_ADD = "player_list_add";
    /** End of {@code handlePlayerInfoRemove}: players removed from the tab list. */
    public static final String PLAYER_LIST_REMOVE = "player_list_remove";
    /** Before {@code LevelRenderer.submitFeatures} collects the gizmos: mods draw world shapes through the game's gizmos. */
    public static final String WORLD_DRAW = "world_draw";
    /** Internal, fired by the generated mod-screen class (not a hook table entry): its {@code init()} ran. */
    public static final String SCREEN_INIT = "screen_init";
    /** Internal, fired by the generated mod-screen class: its {@code removed()} ran (closed or replaced). */
    public static final String SCREEN_REMOVED = "screen_removed";
    /** Internal, fired by the generated mod-screen class: its {@code extractRenderState} ran (canvases and {@code onScreenDraw}). */
    public static final String SCREEN_DRAW = "screen_draw";

    /**
     * Internal: {@code BuiltInRegistries.freeze()} is about to run (both sides): the one window in which
     * the agent may register items; the subject is the {@code BuiltInRegistries} class (docs/registries-phase0.md).
     */
    public static final String REGISTRIES_OPEN = "registries_open";
    /** Server, entry of {@code ServerConfigurationPacketListenerImpl.startConfiguration}: the login's configuration phase starts. */
    public static final String CONFIG_STARTED = "config_started";
    /** Cancellable, server: the client asks to leave the configuration phase ({@code handleConfigurationFinished}). */
    public static final String BEFORE_CONFIG_FINISH = "before_config_finish";
    /** WRAP_INDY on the item stack codecs' "id" getter: a registered item is written as its stand-in. */
    public static final String ITEM_CODEC_HOLDER = "item_codec_holder";
    /** WRAP_INDY on the item stack codecs' "components" getter: the identity goes into custom_data. */
    public static final String ITEM_CODEC_PATCH = "item_codec_patch";
    /** REWRITE_ARGS on the item stack constructors the codecs call: a stand-in becomes the registered item. */
    public static final String ITEM_CODEC_DECODE = "item_codec_decode";

    private static final String GAME_MODE = "net/minecraft/server/level/ServerPlayerGameMode";


    private static final String DISCARDED = "net/minecraft/network/protocol/common/custom/DiscardedPayload";
    // DiscardedPayload.codec(id, max): decoder lambda$codec$1(int max=0, Identifier id=1, FriendlyByteBuf buf=2)
    // checks readableBytes <= max, then skipBytes(readableBytes); the hook runs before skipBytes, so the
    // bytes are still readable. Encoder lambda$codec$0(DiscardedPayload=0, FriendlyByteBuf=1) is `return`.
    // Same class and lambdas in the server and client jars.
    private static final List<HookPoint> NETWORK_26_3 = List.of(
            new HookPoint(DISCARDED, "lambda$codec$1",
                    "(ILnet/minecraft/resources/Identifier;Lnet/minecraft/network/FriendlyByteBuf;)L" + DISCARDED + ";",
                    At.BEFORE_CALL, PAYLOAD_DECODED, 1, 2, "net/minecraft/network/FriendlyByteBuf.skipBytes"),
            new HookPoint(DISCARDED, "lambda$codec$0",
                    "(L" + DISCARDED + ";Lnet/minecraft/network/FriendlyByteBuf;)V", At.ENTRY, PAYLOAD_ENCODE, 0, 1));

    /** The hook table for Minecraft Java Edition 26.3, dedicated server. */
    public static final List<HookPoint> SERVER_26_3 = concat(NETWORK_26_3, List.of(
            // Login-phase registry gate: startConfiguration() sends the brand payload first, so a custom payload
            // can go out at its entry; handleConfigurationFinished(ServerboundFinishConfigurationPacket) is where the
            // client leaves configuration, before the player is placed and any inventory is sent.
            new HookPoint("net/minecraft/server/network/ServerConfigurationPacketListenerImpl", "startConfiguration",
                    "()V", At.ENTRY, CONFIG_STARTED, 0),
            new HookPoint("net/minecraft/server/network/ServerConfigurationPacketListenerImpl",
                    "handleConfigurationFinished",
                    "(Lnet/minecraft/network/protocol/configuration/ServerboundFinishConfigurationPacket;)V",
                    At.CANCEL_ENTRY, BEFORE_CONFIG_FINISH, 0, 1),
            // BuiltInRegistries.freeze()V (private static, no arguments): runs once, after createContents()
            // filled every registry and before they are frozen. The subject is the class constant (slot NONE).
            new HookPoint("net/minecraft/core/registries/BuiltInRegistries", "freeze", "()V",
                    At.ENTRY, REGISTRIES_OPEN, NONE),
            // Registered items are saved as stand-ins (docs/hooks.md, "Lossless registered items"). The
            // ItemStack and ItemStackTemplate record codecs: invokedynamic n=0 is the "id" getter, n=2 the
            // "components" getter; the 3-argument constructors (Holder, int, DataComponentPatch) are what decoding calls.
            new HookPoint("net/minecraft/world/item/ItemStack", "lambda$static$1",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_HOLDER, NONE, NONE, "0"),
            new HookPoint("net/minecraft/world/item/ItemStack", "lambda$static$1",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_PATCH, NONE, NONE, "2"),
            new HookPoint("net/minecraft/world/item/ItemStack", "<init>",
                    "(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/DataComponentPatch;)V",
                    At.REWRITE_ARGS, ITEM_CODEC_DECODE, NONE, NONE,
                    "1:net/minecraft/core/Holder,3:net/minecraft/core/component/DataComponentPatch"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "lambda$static$0",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_HOLDER, NONE, NONE, "0"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "lambda$static$0",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_PATCH, NONE, NONE, "2"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "<init>",
                    "(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/DataComponentPatch;)V",
                    At.REWRITE_ARGS, ITEM_CODEC_DECODE, NONE, NONE,
                    "1:net/minecraft/core/Holder,3:net/minecraft/core/component/DataComponentPatch"),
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
            // ServerPlayer.die(DamageSource=1): does not call LivingEntity.die; the combat tracker still
            // has the death message at entry.
            new HookPoint("net/minecraft/server/level/ServerPlayer", "die",
                    "(Lnet/minecraft/world/damagesource/DamageSource;)V", At.ENTRY, PLAYER_DEATH, 0, 1),
            // PlayerList.respawn(ServerPlayer old=1, boolean=2, Entity$RemovalReason=3) returns the new
            // player; also used for the End exit (reason CHANGED_DIMENSION), which the facade drops.
            new HookPoint("net/minecraft/server/players/PlayerList", "respawn",
                    "(Lnet/minecraft/server/level/ServerPlayer;ZLnet/minecraft/world/entity/Entity$RemovalReason;)"
                            + "Lnet/minecraft/server/level/ServerPlayer;", At.OBJECT_RETURN, PLAYER_RESPAWN, 0, 3),
            // LivingEntity.hurtServer(ServerLevel=1, DamageSource=2, float=3): returning false is the
            // game's own "not hurt" result (every early refusal in it is iconst_0; ireturn).
            new HookPoint("net/minecraft/world/entity/LivingEntity", "hurtServer",
                    "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
                    At.CANCEL_ENTRY_FLOAT, BEFORE_ENTITY_DAMAGE, 0, 2, "3"),
            // LivingEntity.die(DamageSource=1): before handleKillingBlow(), past the already-dead guard.
            new HookPoint("net/minecraft/world/entity/LivingEntity", "die",
                    "(Lnet/minecraft/world/damagesource/DamageSource;)V", At.BEFORE_CALL, ENTITY_DEATH, 0, 1,
                    "handleKillingBlow"),
            // ServerLevel$EntityCallbacks (the level's LevelCallback<Entity>): onTrackingStart/onTrackingEnd run when an
            // entity's chunk section becomes accessible or stops being, and for spawn/removal; onDestroyed runs only for
            // a removal reason that destroys (KILLED, DISCARDED), after onTrackingEnd.
            new HookPoint("net/minecraft/server/level/ServerLevel$EntityCallbacks", "onTrackingStart",
                    "(Lnet/minecraft/world/entity/Entity;)V", At.ENTRY, ENTITY_LOAD, 1),
            new HookPoint("net/minecraft/server/level/ServerLevel$EntityCallbacks", "onTrackingEnd",
                    "(Lnet/minecraft/world/entity/Entity;)V", At.ENTRY, ENTITY_UNLOAD, 1),
            new HookPoint("net/minecraft/server/level/ServerLevel$EntityCallbacks", "onDestroyed",
                    "(Lnet/minecraft/world/entity/Entity;)V", At.ENTRY, ENTITY_REMOVE, 1),
            // ServerPlayerGameMode.useItem(ServerPlayer=1, Level, ItemStack, InteractionHand=4)
            new HookPoint(GAME_MODE, "useItem",
                    "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)"
                            + "Lnet/minecraft/world/InteractionResult;",
                    At.CANCEL_ENTRY, BEFORE_ITEM_USE, 1, 4,
                    "net/minecraft/world/InteractionResult.FAIL:Lnet/minecraft/world/InteractionResult$Fail;"),
            // Player.interactOn(Entity=1, InteractionHand, Vec3): the right click on an entity, called by
            // ServerGamePacketListenerImpl.handleInteract
            new HookPoint("net/minecraft/world/entity/player/Player", "interactOn",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/Vec3;)"
                            + "Lnet/minecraft/world/InteractionResult;", At.ENTRY, ENTITY_INTERACT, 0, 1),
            // Player.interactOn(Entity=1, InteractionHand=2, Vec3): the same method, refusable. this = the player,
            // the extra is Object[] {entity, hand}; cancel = InteractionResult.FAIL (nothing happened)
            new HookPoint("net/minecraft/world/entity/player/Player", "interactOn",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/Vec3;)"
                            + "Lnet/minecraft/world/InteractionResult;",
                    At.CANCEL_ENTRY_SLOTS, BEFORE_ENTITY_INTERACT, 0, NONE,
                    "1,2;net/minecraft/world/InteractionResult.FAIL:Lnet/minecraft/world/InteractionResult$Fail;"),
            // ServerCommonPacketListenerImpl.handleCustomClickAction(ServerboundCustomClickActionPacket=1): the answer to a
            // dialog button with a custom action. Hooked at entry, so it runs on the network thread (before the game moves the
            // packet to the server thread); the game's own handler only writes a debug log line, so cancelling it for our ids
            // (arbor:dialog/...) loses nothing. this = the packet listener.
            new HookPoint("net/minecraft/server/network/ServerCommonPacketListenerImpl", "handleCustomClickAction",
                    "(Lnet/minecraft/network/protocol/common/ServerboundCustomClickActionPacket;)V",
                    At.CANCEL_ENTRY, CUSTOM_CLICK, 0, 1),
            // handleChat(ServerboundChatPacket) hands the work to lambda$handleChat$0, which calls
            // MinecraftServer.getChatDecorator().decorate(player, signed.decoratedContent()) and passes the result to
            // lambda$handleChat$1(PlayerChatMessage=1, Component=2, FilteredText=3), the callback that does
            // message.withUnsignedContent(component) and broadcasts. The text and signature are never touched; only the
            // unsigned content (the game's own channel for server-decorated chat) changes. this = the packet listener.
            new HookPoint("net/minecraft/server/network/ServerGamePacketListenerImpl", "lambda$handleChat$1",
                    "(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/network/chat/Component;"
                            + "Lnet/minecraft/server/network/FilteredText;)V",
                    At.REWRITE_ARGS, CHAT_FORMAT, NONE, NONE,
                    "0:net/minecraft/server/network/ServerGamePacketListenerImpl,"
                            + "1:net/minecraft/network/chat/PlayerChatMessage,2:net/minecraft/network/chat/Component"),
            // Entity.startRiding(Entity=1): the final one-argument form, called by players mounting horses, boats and
            // minecarts and by mobs; it delegates to startRiding(Entity, force=false, ...). Forced rides (/ride, chunk
            // loading via EntityType.loadEntityRecursive) call the three-argument form and are not hooked.
            // Cancel = false ("could not ride").
            new HookPoint("net/minecraft/world/entity/Entity", "startRiding",
                    "(Lnet/minecraft/world/entity/Entity;)Z", At.CANCEL_ENTRY, BEFORE_MOUNT, 0, 1),
            // Animal.spawnChildFromBreeding(ServerLevel=1, Animal=2): called by BreedGoal.breed(). Cancel = return
            // before getBreedOffspring (no baby, no xp); EventBus.cancelled then calls resetLove() on both parents.
            new HookPoint("net/minecraft/world/entity/animal/Animal", "spawnChildFromBreeding",
                    "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;)V",
                    At.CANCEL_ENTRY, BEFORE_BREED, 0, 2),
            // Animal.finalizeSpawnChildFromBreeding(ServerLevel=1, Animal=2, AgeableMob=3): the baby exists, the caller
            // adds it next. Observe only (never cancels): this = parent, extra = Object[] {partner, child}.
            new HookPoint("net/minecraft/world/entity/animal/Animal", "finalizeSpawnChildFromBreeding",
                    "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;"
                            + "Lnet/minecraft/world/entity/AgeableMob;)V",
                    At.CANCEL_ENTRY_SLOTS, ENTITY_BRED, 0, NONE, "2,3;"),
            // useItemOn(ServerPlayer=1, Level=2, ItemStack=3, InteractionHand=4, BlockHitResult=5): the same
            // method as block_use. Cancel = FAIL at entry, the value the game itself returns first when the
            // block's feature is disabled (before the block, the item or any other check ran).
            new HookPoint(GAME_MODE, "useItemOn",
                    "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;",
                    At.CANCEL_ENTRY_SLOTS, BEFORE_BLOCK_INTERACT, 1, NONE,
                    "2,4,5;net/minecraft/world/InteractionResult.FAIL:Lnet/minecraft/world/InteractionResult$Fail;"),
            // ServerExplosion.explode()I: the destroyed positions are computed (local 1), then entities are hurt,
            // then the blocks go. The event sees local 1 live before hurtEntities; a mod edits or clears it.
            new HookPoint("net/minecraft/world/level/ServerExplosion", "explode", "()I",
                    At.BEFORE_CALL, BEFORE_EXPLOSION, 0, 1, "hurtEntities"),
            // PistonBaseBlock.moveBlocks(Level=1, BlockPos=2, Direction=3, boolean=4): after the structure resolver
            // (local 6) said yes, cancel = the resolver says no, the game's own "blocked piston" path.
            new HookPoint("net/minecraft/world/level/block/piston/PistonBaseBlock", "moveBlocks",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Z)Z",
                    At.GATE_CALL, BEFORE_PISTON_MOVE, 6, NONE,
                    "net/minecraft/world/level/block/piston/PistonStructureResolver.resolve#1,2,3"),
            // FireBlock.tick(state, ServerLevel=2, BlockPos=3, RandomSource): the spread loop asks getIgniteOdds
            // for each neighbour (local 11, a reused mutable position); 0 = no fire there.
            new HookPoint("net/minecraft/world/level/block/FireBlock", "tick",
                    "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;"
                            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
                    At.GATE_CALL, BEFORE_FIRE_IGNITE, 0, NONE,
                    "net/minecraft/world/level/block/FireBlock.getIgniteOdds:"
                            + "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I#2,11,3"),
            // FireBlock.checkBurnOut(Level=1, BlockPos=2, int, RandomSource, int)V: the flammable block at pos burns
            new HookPoint("net/minecraft/world/level/block/FireBlock", "checkBurnOut",
                    "(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;I)V",
                    At.CANCEL_ENTRY_SLOTS, BEFORE_FIRE_BURN, 0, NONE, "1,2;"),
            // ServerPlayer.openMenu(MenuProvider=1)OptionalInt: every menu from a block or a villager goes through
            // it. Cancel = OptionalInt.empty(), the value the game returns first for a null provider (before
            // anything is created, so no chest lid opens). The second hook is the call to initMenu(menu)
            // after the ClientboundOpenScreenPacket was sent; local 2 is the AbstractContainerMenu.
            new HookPoint("net/minecraft/server/level/ServerPlayer", "openMenu",
                    "(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;", At.CANCEL_ENTRY,
                    BEFORE_CONTAINER_OPEN, 0, 1, "invoke:java/util/OptionalInt.empty:()Ljava/util/OptionalInt;"),
            new HookPoint("net/minecraft/server/level/ServerPlayer", "openMenu",
                    "(Lnet/minecraft/world/MenuProvider;)Ljava/util/OptionalInt;", At.BEFORE_CALL,
                    CONTAINER_OPEN, 0, 2, "initMenu"),
            // DedicatedServer.saveAllChunks(ZZZ)Z (overrides MinecraftServer's; saveEverything, /save-all and
            // stopServer all call it virtually): it wraps super.saveAllChunks between the notification
            // manager's serverSaveStarted and serverSaveCompleted; the hook is before the second call.
            new HookPoint("net/minecraft/server/dedicated/DedicatedServer", "saveAllChunks", "(ZZZ)Z",
                    At.BEFORE_CALL, WORLD_SAVED, 0, NONE,
                    "net/minecraft/server/notifications/NotificationManager.serverSaveCompleted"),
            // PlayerAdvancements.award(AdvancementHolder=1, String criterion): the one call to
            // AdvancementRewards.grant sits inside "was not done, is done now", so it runs once per advancement.
            new HookPoint("net/minecraft/server/PlayerAdvancements", "award",
                    "(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
                    At.BEFORE_CALL, ADVANCEMENT, 0, 1, "net/minecraft/advancements/AdvancementRewards.grant"),
            // PackRepository.discoverAvailable()Map (server start, every /reload): local 1 is the TreeMap every
            // RepositorySource filled, right before ImmutableMap.copyOf(it) freezes it; mod recipe packs go in here.
            // Only in the server table: the client's resource-pack repository is the same class.
            new HookPoint("net/minecraft/server/packs/repository/PackRepository", "discoverAvailable",
                    "()Ljava/util/Map;", At.BEFORE_CALL, PACKS_DISCOVERED, 1, 0,
                    "com/google/common/collect/ImmutableMap.copyOf"),
            new HookPoint("net/minecraft/commands/Commands", "<init>",
                    "(Lnet/minecraft/commands/Commands$CommandSelection;Lnet/minecraft/commands/CommandBuildContext;)V",
                    At.VOID_RETURN, COMMANDS_CREATED, 0),
            // handleCustomPayload(ServerboundCustomPayloadPacket=1): an empty method in 26.3 (the
            // configuration phase; a payload there has no player yet and is ignored).
            new HookPoint("net/minecraft/server/network/ServerCommonPacketListenerImpl", "handleCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/ServerboundCustomPayloadPacket;)V",
                    At.ENTRY, PAYLOAD_TO_SERVER, 0, 1),
            // ServerGamePacketListenerImpl overrides it (also an empty `return`): the play phase.
            new HookPoint("net/minecraft/server/network/ServerGamePacketListenerImpl", "handleCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/ServerboundCustomPayloadPacket;)V",
                    At.ENTRY, PAYLOAD_TO_SERVER, 0, 1)));

    /** The hook table for Minecraft Java Edition 26.3, client. */
    public static final List<HookPoint> CLIENT_26_3 = concat(NETWORK_26_3, List.of(
            // BuiltInRegistries.freeze()V (private static, no arguments): runs once, after createContents()
            // filled every registry and before they are frozen. The subject is the class constant (slot NONE).
            new HookPoint("net/minecraft/core/registries/BuiltInRegistries", "freeze", "()V",
                    At.ENTRY, REGISTRIES_OPEN, NONE),
            // Registered items are saved as stand-ins (docs/hooks.md, "Lossless registered items"). The
            // ItemStack and ItemStackTemplate record codecs: invokedynamic n=0 is the "id" getter, n=2 the
            // "components" getter; the 3-argument constructors (Holder, int, DataComponentPatch) are what decoding calls.
            new HookPoint("net/minecraft/world/item/ItemStack", "lambda$static$1",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_HOLDER, NONE, NONE, "0"),
            new HookPoint("net/minecraft/world/item/ItemStack", "lambda$static$1",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_PATCH, NONE, NONE, "2"),
            new HookPoint("net/minecraft/world/item/ItemStack", "<init>",
                    "(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/DataComponentPatch;)V",
                    At.REWRITE_ARGS, ITEM_CODEC_DECODE, NONE, NONE,
                    "1:net/minecraft/core/Holder,3:net/minecraft/core/component/DataComponentPatch"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "lambda$static$0",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_HOLDER, NONE, NONE, "0"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "lambda$static$0",
                    "(Lcom/mojang/serialization/codecs/RecordCodecBuilder$Instance;)Lcom/mojang/datafixers/kinds/App;",
                    At.WRAP_INDY, ITEM_CODEC_PATCH, NONE, NONE, "2"),
            new HookPoint("net/minecraft/world/item/ItemStackTemplate", "<init>",
                    "(Lnet/minecraft/core/Holder;ILnet/minecraft/core/component/DataComponentPatch;)V",
                    At.REWRITE_ARGS, ITEM_CODEC_DECODE, NONE, NONE,
                    "1:net/minecraft/core/Holder,3:net/minecraft/core/component/DataComponentPatch"),
            new HookPoint("net/minecraft/client/Minecraft", "onGameLoadFinished",
                    "(Lnet/minecraft/client/GameLoadCookie;)V", At.ENTRY, CLIENT_STARTED, 0),
            new HookPoint("net/minecraft/client/gui/screens/TitleScreen", "init", "()V",
                    At.ENTRY, TITLE_SCREEN, 0),
            new HookPoint("net/minecraft/client/gui/screens/TitleScreen", "init", "()V",
                    At.VOID_RETURN, TITLE_SCREEN_BUILT, 0),
            // extractRenderState(GuiGraphicsExtractor=1, int, int, float): panorama first, then Screen's own
            // extractRenderState (the widgets), then logo, splash and version text. The tree theme draws its
            // leaves just before the widgets and its version line at the end.
            new HookPoint("net/minecraft/client/gui/screens/TitleScreen", "extractRenderState",
                    "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", At.BEFORE_CALL, TITLE_BACKDROP, 0, 1,
                    "net/minecraft/client/gui/screens/Screen.extractRenderState"),
            new HookPoint("net/minecraft/client/gui/screens/TitleScreen", "extractRenderState",
                    "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", At.VOID_RETURN, TITLE_DRAWN, 0, 1),
            // PackRepository(RepositorySource...): the client's repository gets the theme pack source (TreeTheme).
            new HookPoint("net/minecraft/server/packs/repository/PackRepository", "<init>",
                    "([Lnet/minecraft/server/packs/repository/RepositorySource;)V", At.VOID_RETURN,
                    PACK_REPOSITORY_BUILT, 0),
            new HookPoint("net/minecraft/client/gui/screens/PauseScreen", "init", "()V",
                    At.VOID_RETURN, PAUSE_SCREEN_BUILT, 0),
            new HookPoint("net/minecraft/client/gui/screens/options/OptionsScreen", "init", "()V",
                    At.VOID_RETURN, OPTIONS_SCREEN_BUILT, 0),
            // handleLogin(ClientboundLoginPacket): builds the ClientLevel, calls Minecraft.setLevel, creates
            // the LocalPlayer; the hook is at its end (it gets the listener; the agent uses the client it knows).
            new HookPoint("net/minecraft/client/multiplayer/ClientPacketListener", "handleLogin",
                    "(Lnet/minecraft/network/protocol/game/ClientboundLoginPacket;)V", At.VOID_RETURN, JOIN_WORLD, 0),
            // disconnect(Screen, boolean, boolean): the teardown behind every disconnect (Pause screen's
            // Disconnect via disconnectFromWorld, the death screen, a kick through onDisconnect, the
            // connect screen's cancel); the 2-argument overload only delegates. It also runs when there is
            // no world (e.g. cancelling a connection attempt), so the agent only fires the event after a join.
            // (clearClientLevel is NOT it: handleConfigurationStart calls that one, in the middle of a session.)
            new HookPoint("net/minecraft/client/Minecraft", "disconnect",
                    "(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", At.ENTRY, LEAVE_WORLD, 0),
            // ChatComponent: the two entry points for incoming messages (not addClientSystemMessage, the mod's
            // own path). Slot 1 is the Component. Both are called on the client thread.
            new HookPoint("net/minecraft/client/gui/components/ChatComponent", "addServerSystemMessage",
                    "(Lnet/minecraft/network/chat/Component;)V", At.ENTRY, CHAT_RECEIVED, 0, 1),
            new HookPoint("net/minecraft/client/gui/components/ChatComponent", "addPlayerMessage",
                    "(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
                    At.ENTRY, CHAT_RECEIVED, 0, 1),
            // Gui.setScreen(Screen=1): the old screen is Gui.screen() at entry.
            new HookPoint("net/minecraft/client/gui/Gui", "setScreen",
                    "(Lnet/minecraft/client/gui/screens/Screen;)V", At.ENTRY, SCREEN_CHANGED, 0, 1),
            // The packet handlers move to the client thread first (an exception when called elsewhere), so a
            // VOID_RETURN only runs on the client thread.
            new HookPoint("net/minecraft/client/multiplayer/ClientPacketListener", "handleRespawn",
                    "(Lnet/minecraft/network/protocol/game/ClientboundRespawnPacket;)V", At.VOID_RETURN, DIMENSION_CHANGE, 0),
            new HookPoint("net/minecraft/client/multiplayer/ClientPacketListener", "handlePlayerInfoUpdate",
                    "(Lnet/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket;)V",
                    At.VOID_RETURN, PLAYER_LIST_ADD, 0, 1),
            new HookPoint("net/minecraft/client/multiplayer/ClientPacketListener", "handlePlayerInfoRemove",
                    "(Lnet/minecraft/network/protocol/game/ClientboundPlayerInfoRemovePacket;)V",
                    At.VOID_RETURN, PLAYER_LIST_REMOVE, 0, 1),
            // LevelRenderer.submitFeatures: before its call to finalizeGizmoCollection (which drains the
            // render-thread gizmo collector into the frame's primitives).
            new HookPoint("net/minecraft/client/renderer/LevelRenderer", "submitFeatures",
                    "(Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;Z)V",
                    At.BEFORE_CALL, WORLD_DRAW, 0, NONE, "finalizeGizmoCollection"),
            new HookPoint("net/minecraft/client/Minecraft", "tick", "()V", At.ENTRY, CLIENT_TICK, 0),
            new HookPoint("net/minecraft/client/Minecraft", "stop", "()V", At.ENTRY, CLIENT_STOPPING, 0),
            // Hud.extractRenderState(GuiGraphicsExtractor=1, DeltaTracker=2): before its call to
            // extractChat, which only runs when the HUD is not hidden (F1) and not on the level
            // loading screen; hotbar/effects/boss bar are already in, chat and tab list come after.
            new HookPoint("net/minecraft/client/gui/Hud", "extractRenderState",
                    "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
                    At.BEFORE_CALL, HUD_TEXT, 0, 1, "extractChat"),
            // handleCustomPayload(ClientboundCustomPayloadPacket=1): returns at once for a
            // DiscardedPayload (before it moves to the client thread), so the hook is at entry.
            new HookPoint("net/minecraft/client/multiplayer/ClientCommonPacketListenerImpl", "handleCustomPayload",
                    "(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V",
                    At.ENTRY, PAYLOAD_TO_CLIENT, 0, 1),
            // Options.<init>(Minecraft, File): before its one call to load() (which reads options.txt into
            // the keyMappings array); the agent swaps in an array that also holds the mod keys.
            new HookPoint("net/minecraft/client/Options", "<init>",
                    "(Lnet/minecraft/client/Minecraft;Ljava/io/File;)V", At.BEFORE_CALL, CLIENT_OPTIONS, 0,
                    NONE, "load"),
            // ClientLanguage.<init>(Map, boolean): the translation table is final; the agent replaces it
            // with a copy that also holds the mod key names.
            new HookPoint("net/minecraft/client/resources/language/ClientLanguage", "<init>",
                    "(Ljava/util/Map;Z)V", At.VOID_RETURN, CLIENT_LANGUAGE, 0)));

    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String REGISTRY_BUILDER = "net/minecraft/core/registries/BuiltinRegistryBuilder";

    /**
     * The hook table for Minecraft Java Edition 26.4, dedicated server: the 26.3 table with the two entries
     * that moved (docs/spike-26.4.md). Every other hook is unchanged (same owner, name and descriptor).
     * <ul>
     * <li>{@code registries_open}: {@code BuiltInRegistries.freeze()} moved to the new
     *     {@code BuiltinRegistryBuilder.freeze()} (instance method; the subject is that class constant and
     *     the agent maps it to {@code BuiltInRegistries}).</li>
     * <li>{@code commands_created}: {@code Commands} has one constructor, {@code <init>(Consumer)}, and no
     *     dispatcher field any more; the dispatcher is local 2, so the hook goes before the constructor's
     *     one call to {@code ExecutionCommandSource.resultConsumer()}, after the vanilla commands were
     *     registered, and its subject is the dispatcher itself.</li>
     * </ul>
     * (The client table additionally follows {@code Hud.extractRenderState}, which lost its DeltaTracker parameter.)
     */
    public static final List<HookPoint> SERVER_26_4 = moved26_4(SERVER_26_3);

    private static List<HookPoint> moved26_4(List<HookPoint> table26_3) {
        java.util.ArrayList<HookPoint> all = new java.util.ArrayList<>();
        for (HookPoint h : table26_3) {
            if (h.event().equals(REGISTRIES_OPEN)) {
                all.add(new HookPoint(REGISTRY_BUILDER, "freeze", "()V", At.ENTRY, REGISTRIES_OPEN, NONE));
            } else if (h.event().equals(COMMANDS_CREATED)) {
                all.add(new HookPoint(COMMANDS, "<init>", "(Ljava/util/function/Consumer;)V", At.BEFORE_CALL,
                        COMMANDS_CREATED, 2, NONE, "net/minecraft/commands/ExecutionCommandSource.resultConsumer"));
            } else if (h.event().equals(HUD_TEXT)) {
                // Hud.extractRenderState lost its DeltaTracker parameter (graphics stays local 1)
                all.add(new HookPoint(h.owner(), h.method(), "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
                        h.at(), h.event(), h.subjectSlot(), h.secondSlot(), h.call()));
            } else {
                all.add(h);
            }
        }
        return List.copyOf(all);
    }

    /** SPIKE: the 26.4 client table: the same two moves as the server and the Hud.extractRenderState descriptor. */
    public static final List<HookPoint> CLIENT_26_4 = moved26_4(CLIENT_26_3);

    private static List<HookPoint> concat(List<HookPoint> a, List<HookPoint> b) {
        java.util.ArrayList<HookPoint> all = new java.util.ArrayList<>(a);
        all.addAll(b);
        return List.copyOf(all);
    }
}
