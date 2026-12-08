# Hooks (Minecraft Java Edition 26.3)

All names were read from the official, unobfuscated 26.3 server and client jars with `javap`.
`build.sh` re-checks every hook offline against the real jars when `MC_SERVER_INNER_JAR` /
`MC_CLIENT_JAR` are set (`TransformCheck`: the real transformer on the real class, then the JDK
class-file verifier).

## Server (dedicated server)

| Event | Class | Method | Where | Subject |
|-------|-------|--------|-------|---------|
| `server_started` | `net.minecraft.server.dedicated.DedicatedServer` | `initServer()Z` | before each of its 3 `ireturn`s, only when the result is true | `this` |
| `server_tick` | `net.minecraft.server.MinecraftServer` | `tickServer(Ljava/util/function/BooleanSupplier;)V` | method entry | `this` |
| `player_joined` | `net.minecraft.server.players.PlayerList` | `placeNewPlayer(Connection, ServerPlayer, CommonListenerCookie)V` | before its `return` | local 2 (`ServerPlayer`) |
| `server_stopping` | `net.minecraft.server.MinecraftServer` | `stopServer()V` | method entry | `this` |
| `block_use` | `net.minecraft.server.level.ServerPlayerGameMode` | `useItemOn(ServerPlayer, Level, ItemStack, InteractionHand, BlockHitResult)InteractionResult` | method entry | locals 1 (`ServerPlayer`) and 5 (`BlockHitResult.getBlockPos()`) |
| `block_break` | `net.minecraft.server.level.ServerPlayerGameMode` | `destroyBlock(BlockPos)Z` | before each `ireturn` (5), only when true | `this` (its `player` field) and local 1 (`BlockPos`; never reassigned in the method) |
| `chat_message` | `net.minecraft.server.network.ServerGamePacketListenerImpl` | `broadcastChatMessage(PlayerChatMessage)V` (private; the validated message, on the server thread) | method entry | `this` (public `player` field) and local 1 (`PlayerChatMessage.signedContent()`) |
| `before_block_break` (cancellable) | `net.minecraft.server.level.ServerPlayerGameMode` | `destroyBlock(BlockPos)Z` | method entry: `if (LatheBridge.cancel(...)) return false;` | `this` and local 1 (`BlockPos`) |
| `before_chat` (cancellable) | `net.minecraft.server.network.ServerGamePacketListenerImpl` | `broadcastChatMessage(PlayerChatMessage)V` | method entry, before `chat_message`: `if (LatheBridge.cancel(...)) return;` | `this` and local 1 |
| `commands_created` (internal) | `net.minecraft.commands.Commands` | `<init>(Commands$CommandSelection, CommandBuildContext)V` | before its `return` | `this`; the agent adds mod commands to `getDispatcher()` |

### Cancellable events: return paths (javap -c on the 26.3 server jar)

- **Block break.** `destroyBlock(BlockPos)Z` begins with
  `ItemStack.canDestroyBlock(...)`; when that is false the method does `iconst_0; ireturn` before
  touching anything. A cancel takes the same exit (`return false` at entry, before any state is read
  or changed). Its callers: `destroyAndAck(BlockPos, int, String)V` (used by
  `handleBlockBreakAction` for creative breaks, instant breaks and STOP_DESTROY_BLOCK) does `ifeq` on
  the result and on false sends `new ClientboundBlockUpdatePacket(pos, level.getBlockState(pos))` to
  the player, so the client puts the block back; `ServerGamePacketListenerImpl.handlePlayerAction`
  then acks the block-change sequence as usual. The delayed-break path in `tick()` `pop`s the result,
  exactly as the game does for its own refusals. `block_break` (true returns only) does not fire.
- **Chat.** `broadcastChatMessage(PlayerChatMessage)V` (private, called only from
  `lambda$handleChat$1` after decoding, signature-chain checks and filtering) is
  `PlayerList.broadcastChatMessage(...)`, then `detectChatRateSpam()`, then `return`. A cancel returns
  before both: nobody, the sender included, receives the message; the server's chain state was
  already updated by `handleChat`, so the next message from that client is accepted normally.
  `chat_message` comes after the cancel check, so it does not fire either.
- **Fail-safe.** `LatheBridge.cancel` returns false when the agent is not installed or anything
  throws (the error is logged), so the game behaves as without mc-lathe. A listener that throws is
  skipped; a cancel it made before throwing still counts.

Commands use the game's bundled Brigadier library (Mojang's, inside the server jar under
`META-INF/libraries/com/mojang/brigadier/1.3.11`), by reflection through the game's loader:
`LiteralArgumentBuilder.literal(String)`, `ArgumentBuilder.executes(Command)`,
`CommandDispatcher.register(LiteralArgumentBuilder)`, `Command.run(CommandContext)`,
`CommandContext.getSource()`; replies use `CommandSourceStack.sendSystemMessage(Component)` with
`Component.literal(String)`, and the sender name `CommandSourceStack.getTextName()`. Because the
hook is the end of the `Commands` constructor, commands are re-added on `/reload` too.

Arguments and permissions (slice 3): `ArgumentBuilder.then(ArgumentBuilder)` and
`requires(Predicate)`, `CommandContext.getArgument(String, Class)`, `StringArgumentType.word()` /
`greedyString()`, `IntegerArgumentType.integer()` (Brigadier 1.3.11); the game's
`Commands.argument(String, ArgumentType)`, `EntityArgument.player()` /
`getPlayer(CommandContext, String)` (throws the game's `CommandSyntaxException`, which the proxy
passes through so the player sees "No player was found"), and for permissions
`Commands.hasPermission(PermissionCheck)` (returns `PermissionProviderCheck`, a `Predicate`) with
`Commands.LEVEL_ALL / LEVEL_MODERATORS / LEVEL_GAMEMASTERS / LEVEL_ADMINS / LEVEL_OWNERS` for levels
0-4. In 26.3 `CommandSourceStack` holds a `PermissionSet` (`permissions()`), not an int level, so the
game's own check is used rather than a hand-made one. Because `requires` is on the root node, the
game leaves the command out of the tree it sends to players below the level (`Commands.sendCommands`).
The tree is literal -> each argument in order; every node from the last required argument on gets
`executes`, which is how optional arguments work. Brigadier's `then` builds the child at once, so
the chain is built from the last node back.

## Client

| Event | Class | Method | Where | Subject |
|-------|-------|--------|-------|---------|
| `client_started` | `net.minecraft.client.Minecraft` | `onGameLoadFinished(GameLoadCookie)V` (private) | method entry | `this` |
| `title_screen` | `net.minecraft.client.gui.screens.TitleScreen` | `init()V` (protected; runs again after a resize) | method entry | `this` |
| `client_tick` | `net.minecraft.client.Minecraft` | `tick()V` | method entry | `this` |
| `client_stopping` | `net.minecraft.client.Minecraft` | `stop()V` | method entry | `this` |
| `hud_text` | `net.minecraft.client.gui.Hud` | `extractRenderState(GuiGraphicsExtractor, DeltaTracker)V` | before its `invokevirtual extractChat` | `this` and local 1 (`GuiGraphicsExtractor`) |

### HUD (26.3 renders in two phases)

26.3's GUI no longer draws directly: each frame `Gui.extractRenderState(DeltaTracker, boolean, boolean)`
has the new `net.minecraft.client.gui.Hud` fill a `GuiRenderState` through a
`GuiGraphicsExtractor`, and the renderer draws that state later. `Hud.extractRenderState` returns
early on the `LevelLoadingScreen`; when `isHidden` (F1) is set it skips the hotbar, effects and the
second block (demo overlay, scoreboard, overlay message, title, chat, tab list). The hook goes right
before the call to `extractChat`, inside that second block: the HUD is visible, the hotbar/effects/
boss bar are already in, and chat and the player list come after (so they stay on top). The call's
own arguments are already on the stack; the bridge call pushes and pops its own, so the stack is
unchanged (javap of the transformed class shows `aload_0, aload_1, aload_2, ldc "hud_text", aload_0,
aload_1, invokestatic LatheBridge.fire, invokevirtual extractChat`; the verifier passes).
Drawing uses `Hud.getFont()`, `Font.lineHeight` and
`GuiGraphicsExtractor.text(Font, String, int x, int y, int color, boolean shadow)` (which returns on a
null string), `guiWidth()`, `guiHeight()`. Colors are ARGB; the facade makes alpha-0 colors opaque.
The reflection handles are looked up once and cached (the hook runs every frame).

The client jar (sha1 `e877b6a07acd633fb3bb475002175cec036e7b87`, from the 26.3 version JSON) has
11,383 classes, also with full names. Verifying the transformed `Minecraft` class needs the
client's libraries (e.g. authlib) for hierarchy lookups: pass them as `MC_CLIENT_LIBS`.

`DedicatedServer` overrides `tickServer` and `stopServer` and calls `super` unconditionally near the
start of each, so the entry hooks fire once. `DedicatedPlayerList` extends `PlayerList` and does not
override `placeNewPlayer`.

## How a hook reaches a mod

1. `-javaagent:mc-lathe-agent.jar` runs `LatheAgent.premain` before the bundler's `main`. The agent
   manifest's `Boot-Class-Path` puts `mc-lathe-bridge.jar` on the bootstrap class path.
2. The agent loads `mods/*.jar` with `ServiceLoader` and calls each mod's `onLoad`.
3. `HookTransformer` (JDK `java.lang.classfile`) rewrites the hooked methods as their classes load,
   adding `LatheBridge.fire(event, subject[, second])` (or `if (LatheBridge.cancel(...)) return ...;`
   for cancellable hooks; several hooks may share a method). Stack maps are recomputed using the game's own loader
   as a resource source. On any error the class loads unchanged and a line is logged.
4. `LatheBridge` (bootstrap, java.base only) forwards to the agent's `EventBus`, which calls the mod
   listeners and catches anything they throw.

Why the bootstrap class path: the bundler creates the game's `URLClassLoader` with parent =
the system loader's parent (the platform loader), so the agent jar on the application class path
is invisible to game classes.
