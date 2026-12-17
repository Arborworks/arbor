# Hooks (Minecraft Java Edition 26.3)

All names were read from the official, unobfuscated 26.3 server and client jars with `javap`.
`./gradlew check` (and `./check.sh`) re-checks every hook offline against the real jars when
`MC_SERVER_INNER_JAR` / `MC_CLIENT_JAR` are set (`TransformCheck`: the real transformer on the real
class, then the JDK class-file verifier).

## Which table: the game version

The agent reads `version.json` at the root of the game jar (in the 26.3 server bundler jar, the
inner server jar and the client jar; `"id": "26.3"`) and picks the hook table for that version
(`HookTables`): today `server-26.3` and `client-26.3`. The system class loader sees the file on
both sides; if it ever does not, the transformer reads it through the loader of the first class
that can see it (the game's own loader). Log line: `game version 26.3 -> hook table server-26.3 (12 hooks)`.

An unknown version gets one loud line and **no hooks**; the game runs unchanged:
`UNSUPPORTED game version 26.4 (SERVER): no hooks, the game runs unchanged; this Arbor supports 26.3`.
`TransformCheck` picks its table the same way and fails on an unknown version.

**Adding a version** (26.4 when it is released): javap every hook below on the new jars, add
`SERVER_26_4`/`CLIENT_26_4` tables to `HookPoint` and a `"26.4"` entry to `HookTables`, then run
`ARBOR_GAME_VERSION=26.4 ARBOR_DL=<26.4 downloads> ./check.sh` and the 26.3 check again.
A release candidate may be dry-run but is never listed as supported.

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
| `before_block_break` (cancellable) | `net.minecraft.server.level.ServerPlayerGameMode` | `destroyBlock(BlockPos)Z` | method entry: `if (ArborBridge.cancel(...)) return false;` | `this` and local 1 (`BlockPos`) |
| `before_chat` (cancellable) | `net.minecraft.server.network.ServerGamePacketListenerImpl` | `broadcastChatMessage(PlayerChatMessage)V` | method entry, before `chat_message`: `if (ArborBridge.cancel(...)) return;` | `this` and local 1 |
| `player_left` | `net.minecraft.server.players.PlayerList` | `remove(ServerPlayer)V` (quit, kick, server stop) | method entry, before the player leaves the level and the list | local 1 (`ServerPlayer`) |
| `before_block_place` (cancellable) | `net.minecraft.world.item.BlockItem` | `place(BlockPlaceContext)InteractionResult` | method entry: `if (ArborBridge.cancel(...)) return InteractionResult.FAIL;` | `this` and local 1 (`UseOnContext.getPlayer()`, `BlockPlaceContext.getClickedPos()`) |
| `player_death` | `net.minecraft.server.level.ServerPlayer` | `die(DamageSource)V` | method entry (this override does not call `LivingEntity.die`) | `this` and local 1 (`DamageSource`); the death text is `getCombatTracker().getDeathMessage().getString()` |
| `player_respawn` | `net.minecraft.server.players.PlayerList` | `respawn(ServerPlayer, boolean, Entity$RemovalReason)ServerPlayer` | before its `areturn`, returned (new) player stays on the stack | the returned `ServerPlayer` and local 3 (the reason); only `KILLED` (the respawn after death) gives an event, `CHANGED_DIMENSION` (End exit) does not |
| `before_entity_damage` (cancellable) | `net.minecraft.world.entity.LivingEntity` | `hurtServer(ServerLevel, DamageSource, float)Z` | method entry: `if (ArborBridge.cancelWithAmount(...)) return false;` | `this`, local 2 (`DamageSource`), local 3 (the float amount) |
| `entity_death` | `net.minecraft.world.entity.LivingEntity` | `die(DamageSource)V` | before its call to `handleKillingBlow()`, i.e. after the `isRemoved() \|\| dead` guard | `this` and local 1; players never get here (`ServerPlayer.die` has its own body) |
| `entity_load` | `net.minecraft.server.level.ServerLevel$EntityCallbacks` | `onTrackingStart(Entity)V` (the level's `LevelCallback<Entity>`; the bridge method `onTrackingStart(Object)` calls it) | method entry: the entity's chunk section became accessible, or it was added (spawn, arrival from another dimension) | local 1 (`Entity`); `ServerPlayer`s give no event (they have `player_joined`) |
| `entity_unload` | `net.minecraft.server.level.ServerLevel$EntityCallbacks` | `onTrackingEnd(Entity)V` | method entry: the section stopped being accessible (chunk unload), or the entity was removed or left the dimension | local 1; players give no event |
| `entity_remove` | `net.minecraft.server.level.ServerLevel$EntityCallbacks` | `onDestroyed(Entity)V` | method entry: `PersistentEntitySectionManager$Callback.onRemove` calls it only when `Entity$RemovalReason.shouldDestroy()` (KILLED, DISCARDED; not UNLOADED_TO_CHUNK, UNLOADED_WITH_PLAYER, CHANGED_DIMENSION), after `onTrackingEnd` | local 1; after the mods' listeners ran, Arbor deletes every mod's `entities/<uuid>.properties` |
| `before_item_use` (cancellable) | `net.minecraft.server.level.ServerPlayerGameMode` | `useItem(ServerPlayer, Level, ItemStack, InteractionHand)InteractionResult` | method entry: `if (ArborBridge.cancel(...)) return InteractionResult.FAIL;` | local 1 (`ServerPlayer`) and local 4 (`InteractionHand`); the stack is `getItemInHand(hand)` |
| `packs_discovered` | `net.minecraft.server.packs.repository.PackRepository` | `discoverAvailable()Map` | before its call to `ImmutableMap.copyOf(Map)` | local 1 (the `TreeMap` of pack id -> `Pack` being built) and `this`; Arbor puts `arbor/<mod>` into the map, so `/reload` rediscovers it and `/datapack` lists it |
| `entity_interact` | `net.minecraft.world.entity.player.Player` | `interactOn(Entity, InteractionHand, Vec3)InteractionResult` | method entry (`ServerGamePacketListenerImpl.handleInteract` calls it for the right-click packet; attacks are another packet) | `this` and local 1 (the target `Entity`) |
| `before_entity_interact` (cancellable) | `net.minecraft.world.entity.player.Player` | `interactOn(Entity, InteractionHand, Vec3)InteractionResult` (the method `entity_interact` hooks; `ServerPlayer` does not override it) | method entry: `if (ArborBridge.cancel(...)) return InteractionResult.FAIL;`, after `entity_interact` | `this` (the player) and `Object[] {local 1 Entity, local 2 InteractionHand}`; the held stack is `getItemInHand(hand)`. `FAIL` is returned before `Entity.interact` and `ItemStack.interactLivingEntity`, so nothing is milked, sheared, named, saddled or traded |
| `chat_format` (value) | `net.minecraft.server.network.ServerGamePacketListenerImpl` | `lambda$handleChat$1(PlayerChatMessage, Component, FilteredText)V` (the callback `handleChat` queues after `ChatDecorator.decorate`) | method entry: `ArborBridge.rewriteArgs(...)`; the decorated `Component` (local 2) may be replaced before `message.withUnsignedContent(component)` | `Object[] {this, local 1 PlayerChatMessage, local 2 Component}`. Only the unsigned content changes: the signed text and signature are untouched, so vanilla clients accept the message and show it with the "modified" marker. The `<name>` frame is not changed |
| `before_mount` (cancellable) | `net.minecraft.world.entity.Entity` | `startRiding(Entity)Z` (final; the form players, mobs, horses, boats and minecarts use) | method entry: `if (ArborBridge.cancel(...)) return false;` | `this` (the rider) and local 1 (the vehicle). Forced rides (`/ride`, passengers loaded with a chunk) call the three-argument form and are not hooked, so saved passengers are never dropped |
| `before_breed` (cancellable) | `net.minecraft.world.entity.animal.Animal` | `spawnChildFromBreeding(ServerLevel, Animal)V` (called by `BreedGoal.breed`) | method entry: `if (ArborBridge.cancel(...)) return;` | `this` (a parent) and local 2 (the partner). No baby, no xp; on cancel Arbor calls `resetLove()` on both parents so the breed goal does not retry every tick (no breeding cooldown is set) |
| `entity_bred` | `net.minecraft.world.entity.animal.Animal` | `finalizeSpawnChildFromBreeding(ServerLevel, Animal, AgeableMob)V` | method entry (observe only; `ArborBridge.cancel` result is ignored: the event is not cancellable) | `this` (a parent) and `Object[] {local 2 partner, local 3 child}`; the child is not yet added to the world |
| `before_block_interact` (cancellable) | `net.minecraft.server.level.ServerPlayerGameMode` | `useItemOn(ServerPlayer, Level, ItemStack, InteractionHand, BlockHitResult)InteractionResult` (the method `block_use` hooks) | method entry: `if (ArborBridge.cancel(...)) return InteractionResult.FAIL;`, before `block_use` | local 1 (`ServerPlayer`) and `Object[] {local 2 Level, local 4 InteractionHand, local 5 BlockHitResult}` |
| `custom_click` (cancellable) | `net.minecraft.server.network.ServerCommonPacketListenerImpl` | `handleCustomClickAction(ServerboundCustomClickActionPacket)V` (the game's own body only writes a debug log line and calls `MinecraftServer.handleCustomClickAction(Identifier, Optional<Tag>)`, which logs the same) | method entry: `if (ArborBridge.cancel(...)) return;`, **before** the game moves the packet to the server thread (so on the network thread) | `this` and local 1 (`ServerboundCustomClickActionPacket`: `id()` the `Identifier`, `payload()` the `Optional<Tag>`). Only ids starting `arbor:dialog/` are taken (and cancelled); the answer callback is moved to the server thread with `MinecraftServer.execute(Runnable)` |
| `before_container_open` (cancellable) | `net.minecraft.server.level.ServerPlayer` | `openMenu(MenuProvider)OptionalInt` | method entry: `if (ArborBridge.cancel(...)) return OptionalInt.empty();` | `this` and local 1 (`MenuProvider`; `getDisplayName().getString()` is the title, `getBlockPos()` exists when it is a `BlockEntity`) |
| `container_open` | `net.minecraft.server.level.ServerPlayer` | `openMenu(MenuProvider)OptionalInt` | before its call to `initMenu(AbstractContainerMenu)`, after `ClientboundOpenScreenPacket` was sent | `this` and local 2 (the menu; `getType()` looked up in `BuiltInRegistries.MENU`); the provider is the one seen by `before_container_open` |
| `before_explosion` (cancellable in effect) | `net.minecraft.world.level.ServerExplosion` | `explode()I` | before its call to `hurtEntities()`: `fire(event, this, local 1)` | `this` and local 1 (the `List<BlockPos>` the game then destroys and, for a fiery blast, sets alight). The facade edits that list in place: a removed element is spared, `cancel()` clears it. Entity damage is not affected |
| `before_piston_move` (cancellable) | `net.minecraft.world.level.block.piston.PistonBaseBlock` | `moveBlocks(Level, BlockPos, Direction, boolean)Z` | after the call to `PistonStructureResolver.resolve()Z` (`GATE_CALL`): a cancel turns its result to `false`, the game's own blocked-piston path | local 6 (the resolver; `getToPush()`, `getToDestroy()`, `getPushDirection()`) and `Object[] {local 1 Level, local 2 BlockPos, local 3 Direction}` |
| `before_fire_ignite` (cancellable) | `net.minecraft.world.level.block.FireBlock` | `tick(BlockState, ServerLevel, BlockPos, RandomSource)V` | after each call to `getIgniteOdds(LevelReader, BlockPos)I` in the spread loop (`GATE_CALL`): a cancel turns the odds to 0, so no fire appears there | `this` and `Object[] {local 2 ServerLevel, local 11 the candidate position (a reused MutableBlockPos: copied at once), local 3 the burning fire's position}`; delivered to `onBeforeFireSpread` with `kind() == "ignite"` |
| `before_fire_burn` (cancellable) | `net.minecraft.world.level.block.FireBlock` | `checkBurnOut(Level, BlockPos, int, RandomSource, int)V` | method entry: `if (ArborBridge.cancel(...)) return;` | `this` and `Object[] {local 1 Level, local 2 BlockPos of the block that would burn}`; delivered to `onBeforeFireSpread` with `kind() == "burn"` |
| `player_moved` (internal, no hook) | `MinecraftServer.tickServer` (`server_tick`) | none: the agent reads `getPlayerList().getPlayers()` locations every 5th tick | from the tick | per player whose block position or dimension differs from the last look; see Server reach |
| `world_saved` | `net.minecraft.server.dedicated.DedicatedServer` | `saveAllChunks(ZZZ)Z` (overrides `MinecraftServer.saveAllChunks`; `saveEverything` (autosave, `/save-all`) and `stopServer` call it virtually) | before its call to `NotificationManager.serverSaveCompleted()`, i.e. after `super.saveAllChunks` returned | `this`; the agent adds `shutdown` = "`server_stopping` already fired" |
| `advancement` | `net.minecraft.server.PlayerAdvancements` | `award(AdvancementHolder, String)Z` | before its one call to `AdvancementRewards.grant(ServerPlayer)`, which only runs when the advancement was not done and is done now (once per completion, not per criterion) | `this` (its private `player` field, read by reflection) and local 1 (`AdvancementHolder.id()`; the title is `value().display()` -> `DisplayInfo.title().getString()`, empty without a display) |
| `server_empty` (internal, no hook) | `PlayerList.remove` (`player_left`) | none: after `player_left`, if at most one player is listed, the agent checks the list again one tick later | scheduler | fires only when the list is empty then and the server is not stopping |
| `commands_created` (internal) | `net.minecraft.commands.Commands` | `<init>(Commands$CommandSelection, CommandBuildContext)V` | before its `return` | `this`; the agent adds mod commands to `getDispatcher()` |

New hook kinds for these: `CANCEL_ENTRY_FLOAT` (cancellable, with a float parameter: `ArborBridge.cancelWithAmount`)
and `OBJECT_RETURN` (before `areturn`, the returned object is the subject: `ArborBridge.fireResult`).
Proven on a real 26.3 server by `check.sh` (third run): damage allowed and cancelled with the health read back
through the game's `data get`, `kill` -> death -> bot sends `PERFORM_RESPAWN` -> respawn, item use allowed and
refused, items given/taken/read (incl. `arbor_id`), entity interact, entity death with a killer. Transformed
classes also pass the JDK verifier (`TransformCheck`; `LivingEntity` needs fastutil in `MC_SERVER_LIBS`, which `check.sh` adds from the client libs).

### What the main server hooks look like in game

Real 26.3 client screenshots (retaken by `scripts/client-steps-doc-shots-guides.sh`). `player_joined`
(`onPlayerJoin` plus `player.sendMessage`) shows as chat lines; the chat is opened here so that the whole history
is visible. The first line comes from a client mod (`onJoinWorld` with `client.showMessage`), the other two from
server mods:

![Chat after joining: greetings sent by the client mod and by two server mods](media/guide-greeter-chat.png)

A command (`commands().command(...)` with `sender.reply`) is typed with the slash and answers in chat. The
example mod's `/hello` also lists the loaded mods:

![The reply to /hello in the chat](media/guide-command-reply.png)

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
- **Block place.** `BlockItem.place(BlockPlaceContext)` is the only `place` in the item classes
  (javap over `net/minecraft/world/item/*`: no subclass overrides it; `DoubleHighBlockItem` overrides
  only `placeBlock`, which `place` calls). Its own refusals (feature disabled, `canPlace` false, no
  placement state, `placeBlock` false) all `getstatic InteractionResult.FAIL; areturn` before any
  change; a cancel returns the same value at entry, so the item is not used up. The client's
  prediction is undone because the game's use-item-on handler resends the clicked block and its
  neighbour (proven: the bot gets a block update with state 0, air, for the refused position).
  Placements without a player (`getPlayer()` null, e.g. dispensers) fire no event.
- **Entity damage.** The four early refusals in `LivingEntity.hurtServer` (javap -c) are
  `iconst_0; ireturn` (players reach it through `ServerPlayer.hurtServer` -> `Player.hurtServer` by `invokespecial`;
  `Avatar` declares none), so a cancel returns
  `false` at entry: no health change, no hurt effects. The game's own checks come first for players:
  `ServerPlayer.hurtServer` returns before reaching `LivingEntity` when `isInvulnerableTo` (creative
  mode and most damage types), so such hits never produce the event (the console's reply to a
  refused `damage` is "Target is invulnerable to the given damage type", the same as for the game's
  own refusal). The `float` goes to the bridge as a boxed value inside an `Object[]` (`HookPoint.At.CANCEL_ENTRY_FLOAT`).
  Entity classes that override `hurtServer` without calling `super` are not covered (not enumerated).
  `DamageEvent.attacker()` is `DamageSource.getEntity()` (the causing entity, e.g. the shooter) and
  `directAttacker()` is `DamageSource.getDirectEntity()` (e.g. the arrow); both are empty for environmental damage
  (javap `-p`: both are public no-arg methods returning `Entity`, backed by the fields `causingEntity` and `directEntity`).
  Proven by `check.sh`: `damage ArborBot 100 minecraft:player_attack by ArborBot` logs the player as both.
- **Block events: dimension and chunk.** `BlockEvent.dimension()` is the acting player's level (`Entity.level()`,
  `Level.dimension().identifier()`; block use, break and place all act in the player's own level) and
  `chunk()` is `BlockPos.chunk(dimension)`: `Math.floorDiv(x, 16)` / `floorDiv(z, 16)`, the game's block-to-chunk
  shift for negatives too (unit-tested in `DispatchSmokeTest`; `Location.chunk()` floors the doubles first).
  Proven by `check.sh`: the break log line carries `in minecraft:overworld, chunk minecraft:overworld X, Z`.
- **Item use.** `ServerPlayerGameMode.useItem` returns `InteractionResult.PASS` for spectators and
  cooldowns before doing anything; a cancel returns `FAIL` (the same static used by the block place
  hook) at entry, before the item's `use`, so nothing is consumed or thrown (proven: a snowball stays in the stack).
- **Fail-safe.** `ArborBridge.cancel` returns false when the agent is not installed or anything
  throws (the error is logged), so the game behaves as without arbor. A listener that throws is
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

Subcommands, aliases and choices (A4) use the same calls plus `ArgumentBuilder.redirect(CommandNode)`,
`CommandNode.getChild/getRequirement/getCommand`, `RequiredArgumentBuilder.suggests(SuggestionProvider)`,
`SuggestionsBuilder.getRemainingLowerCase/suggest/buildFuture`, `LiteralMessage` and
`SimpleCommandExceptionType.create()`. A subcommand is a literal child of the command's literal node (children are
built first, since `then` builds at once) with its own `requires` for its permission level; the game leaves it out of the
tree it sends to a player below the level, so tab completion shows only the literals that player may run. An alias is
`literal(alias)` with the target's requirement and command copied onto it, plus `redirect(target)`: `/alias rest` parses
`rest` against the target's children, and bare `/alias` runs the target's own handler (a redirect does not copy either).
A `Choice` argument is `StringArgumentType.word()` with a `SuggestionProvider` (a `Proxy` over Brigadier's interface).
The game did not register that provider by name, so `ClientboundCommandsPacket` writes `minecraft:ask_server` for it:
the client asks on tab and the answer is the words starting with what was typed. The check against the set happens
when the command runs, before the mod's handler: a word not in the set (case ignored; the listed spelling is passed on)
throws a `CommandSyntaxException` that the game prints in red. It is not in the parser because a custom `ArgumentType`
has no entry in the game's argument type registry and could not be sent to clients.

Dynamic suggestions (`CommandBuilder.suggests(SuggestionProvider)`) reuse that mechanism for any WORD/TEXT/INTEGER
argument: the same `Proxy` over `com.mojang.brigadier.suggestion.SuggestionProvider` (so the tree says
`minecraft:ask_server` and an unmodified client asks on tab), but `getSuggestions(CommandContext, SuggestionsBuilder)`
calls the mod's callback with the sender (from `CommandContext.getSource`) and `SuggestionsBuilder.getRemaining` (the
partial word, original case), then `SuggestionsBuilder.suggest(String)` for each word and `buildFuture()`. The game
handles the suggestion request on the server thread, so the callback runs there: it is not moved to another
thread (it could not finish before the reply), a callback over 50 ms is logged once, and an exception is logged
once per argument and means no suggestions. Arbor keeps words that start with the partial (case ignored), drops blanks,
spaces, nulls and duplicates, and sends at most 100. Suggestions never restrict input. Game names touched:
`SuggestionProvider.getSuggestions`, `SuggestionsBuilder.getRemaining/suggest/buildFuture`, `CommandContext.getSource`
(all already used above except `getRemaining`). `Server.knownPlayerNames()` reads the user cache like `playerId`:
`MinecraftServer.services()` -> `nameToIdCache()` -> the `profilesByName` map values -> `nameAndId().name()`
(the map is copied before it is read).

### Server reach: block interaction, containers, moves, boss bars, sidebar

- **Block interaction (`before_block_interact`).** `ServerPlayerGameMode.useItemOn` (javap -c) begins
  with `BlockHitResult.getBlockPos`, `Level.getBlockState`, `Block.isEnabled(enabledFeatures)`; when the
  block's feature is off it does `getstatic InteractionResult.FAIL; areturn`, before the block or the item is
  touched. A cancel returns the same `FAIL` at entry (a `Fail`, so `consumesAction()` is false: no swing, no
  advancement trigger, the item is not used up). The only caller, `ServerGamePacketListenerImpl.handleUseItemOn`,
  then does what it does for any non-consumed click (resends the clicked block and the one next to it, acks the
  sequence), which undoes the client's prediction (a door that looked open closes again). `block_use` comes after
  the cancel check, so a refused click fires neither it nor `onBlockUse`. The hook needs three locals, so
  `At.CANCEL_ENTRY_SLOTS` passes an `Object[]` as the second subject. It fires for both hands and for an empty hand.
- **Containers.** Every block and villager menu is `ServerPlayer.openMenu(MenuProvider)` (javap -c: null provider ->
  `OptionalInt.empty()`; then `nextContainerCounter`, `provider.createMenu(...)`, a `null` menu -> `empty()`, the
  `ClientboundOpenScreenPacket`, `initMenu(menu)`, `OptionalInt.of(id)`). The cancel returns `OptionalInt.empty()` at
  entry, the same value as its null-provider exit, before any menu exists (a chest's `startOpen` / lid never runs).
  It cannot report the menu type (the menu is built after), so `container_open` is a second hook before `initMenu`
  with the menu in local 2; `Facades.OPENING` carries the provider from the first hook to the second so the event has
  title and block. `openHorseInventory`, `openNautilusInventory`, `openItemGui` and `openCommandBlock` are other
  methods and are not hooked. A double chest's provider is an anonymous `MenuProvider` (no `getBlockPos`), so its `pos()` is empty.
  New transformer detail: a cancel on an object method can return the result of a static call
  (`"invoke:java/util/OptionalInt.empty:()Ljava/util/OptionalInt;"`).
- **Moves and areas.** No per-packet hook: players are moved by movement packets, teleports, vehicles and
  portals from different methods. `PlayerMoves` reads each player's location every `Events.MOVE_CHECK_TICKS`
  (5) server ticks and reports those whose block position or dimension changed (the first look after joining has
  an empty `from`). It costs nothing while no listener exists. `onEnterArea` / `onLeaveArea` are default methods on
  `Events` built on `onPlayerMove` (and `onPlayerLeave` for a disconnect inside an area).
- **Boss bars.** The game's own `ServerBossEvent` (extends `BossEvent`), no hook: `new ServerBossEvent(UUID, Component,
  BossBarColor, BossBarOverlay)`, `setName`, `setProgress(float)`, `setColor`, `setOverlay`, `addPlayer(ServerPlayer)`,
  `removePlayer`, `removeAllPlayers`; the game sends the add/update/remove packets. Enum constants `PINK BLUE RED GREEN
  YELLOW PURPLE WHITE` and `PROGRESS NOTCHED_6 NOTCHED_10 NOTCHED_12 NOTCHED_20` match the API enums by name. A player who
  leaves (`player_left`) is removed from every bar, a player who respawns after death (`player_respawn`, new object) is added again.
- **Sidebar.** The server's `ServerScoreboard` (`MinecraftServer.getScoreboard()`), no hook: objective `arbor_sidebar` from
  `Scoreboard.addObjective(String, ObjectiveCriteria.DUMMY, Component, RenderType.INTEGER, false, BlankFormat.INSTANCE)`
  (blank number format: the scores are not printed), `setDisplayObjective(DisplaySlot.SIDEBAR, objective)`, one score holder per
  line from the static `ScoreHolder.forNameOnly(String)` with `getOrCreatePlayerScore(holder, objective).set(n)` counting down
  from the top, `resetSinglePlayerScore` for lines that went, `removeObjective` on clear. The game sends the packets. The
  objective is removed at `server_stopping` (the hook is at the entry of `stopServer`, before the world is saved), so the
  world file never holds it.
- **Per-player sidebar** (`Player.sidebar()`, `PlayerSidebars`): packets sent to one player's connection only
  (`ServerPlayer.connection`, `send(Packet)`), the shared scoreboard is never touched. `ClientboundSetObjectivePacket(Objective, int)`
  with `METHOD_ADD` 0 / `METHOD_REMOVE` 1 / `METHOD_CHANGE` 2, `ClientboundSetDisplayObjectivePacket(DisplaySlot, Objective)`,
  `ClientboundSetScorePacket(String owner, String objective, int, Optional<Component>, Optional<NumberFormat>)` and
  `ClientboundResetScorePacket(String, String)` (all public constructors, javap -p). The objective object is built with the public
  `Objective(Scoreboard, String, ObjectiveCriteria, Component, RenderType, boolean, NumberFormat)` and never added to the
  scoreboard (it only gives the packet its name, title and number format). Name `arbor_psb`, blank number format like the shared one.
  The scoreboard comes from `Entity.level()` / `Level.getScoreboard()`. Clearing sends METHOD_REMOVE and, if the shared
  `arbor_sidebar` exists, a display packet that puts it back in the slot for that player. The client keeps its own scoreboard, so
  state is per connection object (new on join, same after a respawn); nothing is written to the world. Verified by two bots
  (`scripts/run-test-server.sh`): each sees only its own lines, the shared sidebar returns on clear.

## Game names the API uses (server)

All by reflection through the game's own class loader (`Reflect`, `GameAccess`); read with javap
from the 26.3 server jar.

| API | Game |
|-----|------|
| `Player.uuid/location` | `Entity.getUUID()`, `getX/getY/getZ()`, `getYRot/getXRot()`, `level()`; `Level.dimension()` -> `ResourceKey.identifier()` |
| `Player.teleport` | `ServerLevel.getServer()`, `MinecraftServer.getAllLevels()`, `ServerPlayer.teleportTo(ServerLevel, double, double, double, Set<Relative>, float, float, boolean)` with an empty set (absolute) |
| `Player.sendMessage/sendActionBar` | `ServerPlayer.sendSystemMessage(Component, boolean overlay)`, `Component.literal(String)` |
| `Text` -> `Player.sendMessage(Text)`, `CommandSender.reply(Text)`, `Server.broadcast(Text)` | `Component.literal(String)`, `MutableComponent.setStyle(Style)` / `append(Component)`, `Style.EMPTY` + `withColor(int)` / `withBold(Boolean)` / `withItalic(Boolean)` / `withUnderlined(Boolean)` / `withClickEvent(ClickEvent)` / `withHoverEvent(HoverEvent)`, `ClickEvent$RunCommand(String)` / `ClickEvent$SuggestCommand(String)` / `ClickEvent$OpenUrl(URI)`, `HoverEvent$ShowText(Component)`, then `ServerPlayer.sendSystemMessage(Component, boolean)` / `PlayerList.broadcastSystemMessage(Component, boolean)` |
| `Player.hasPermission(node)`, `CommandBuilder.permission(node, level)` | no game name beyond the existing op-level check (`Commands.hasPermission(Commands.LEVEL_*)` on the player's `CommandSourceStack`); the node check is `ArgumentBuilder.requires(Predicate)` with `CommandSourceStack.getPlayer()` |
| `Player.sendTitle` | `ServerPlayer.connection` -> `ServerCommonPacketListenerImpl.send(Packet)` with `ClientboundSetTitlesAnimationPacket(10, 70, 20)`, `ClientboundSetSubtitleTextPacket(Component)`, `ClientboundSetTitleTextPacket(Component)` |
| `Player.permissionLevel`, `CommandSender.hasPermission` | `Commands.hasPermission(Commands.LEVEL_*)` (a `Predicate` on `CommandSourceStack`), tested on the sender's source or `ServerPlayer.createCommandSourceStack()`; highest passing level. Fails closed (level 0) if unavailable. |
| `CommandSender.player` | `CommandSourceStack.getPlayer()` (null for the console) |
| `Server.players/player/broadcast` | `MinecraftServer.getPlayerList()`, `PlayerList.getPlayers()`, `getPlayer(UUID)`, `getPlayerByName(String)`, `broadcastSystemMessage(Component, boolean)` |
| `EntityRef`, `DamageEvent`, `EntityDeath` | `Entity.getType()`, `EntityType.getKey(EntityType)` (static, `Identifier`), `Entity.getUUID()`, `DamageSource.typeHolder()`, `Holder.unwrapKey()`, `ResourceKey.identifier()` (fallback `DamageSource.getMsgId()`), `DamageSource.getEntity()`; a player is recognised by `Player.getInventory()` (only `Player` has it; `getPlainTextName` is inherited by every `Entity`, so it cannot tell) |
| `PlayerDeath.message` | `LivingEntity.getCombatTracker()`, `CombatTracker.getDeathMessage()`, `Component.getString()` |
| `Player.heldItem/ItemView` | `LivingEntity.getMainHandItem()`, `getItemInHand(InteractionHand)`, `ItemStack.isEmpty/getItem/getCount`, `BuiltInRegistries.ITEM`, `Registry.getKey(Item)`, `DataComponentHolder.get(DataComponentType)` with `DataComponents.CUSTOM_DATA`, `CustomData.copyTag()`, `CompoundTag.getString(String)` -> `Optional<String>` (key `arbor_id`) |
| `Player.give` | `Identifier.tryParse`, `Registry.containsKey(Identifier)` / `getValue(Identifier)`, `new ItemStack(ItemLike, int)` (one, then `getMaxStackSize()` / `setCount` per stack), `Player.getInventory()`, `Inventory.add(ItemStack)`, leftovers `Entity.spawnAtLocation(ServerLevel, ItemStack)` |
| `Player.take` | `Inventory.getNonEquipmentItems()` (the 36 main slots), `ItemStack.shrink(int)`, `Inventory.setChanged()` |
| `Player.takeArbor`, `Player.countArbor` | as `Player.take`, matching the stack's `minecraft:custom_data` string `arbor_id` (Arbor's own key) instead of the item id |
| `Player.shrinkHeld` | `Player.getMainHandItem()`, `ItemStack.shrink(int)`, `Inventory.setChanged()` |
| `PlayerDeath.killer` | `DamageSource.getEntity()` (the causing entity, so a projectile gives its owner), a `ServerPlayer` check as for `EntityDeath.killer` |
| `Server.playerId` | `PlayerList.getPlayerByName`, then `MinecraftServer.services()`, `Services.nameToIdCache()`, the resolver's private `profilesByName` map, `GameProfileInfo.nameAndId()`, `NameAndId.id()` (the `usercache.json` store; `UserNameToIdResolver.get(String)` is not used because it asks Mojang on a miss) |
| `BlockInteractEvent.blockId/dimension/hand` | `Level.getBlockState(BlockPos)`, `BlockState.getBlock()`, `BuiltInRegistries.BLOCK.getKey`, `Level.dimension()`, `InteractionHand.name()` |
| `ContainerOpenEvent`, `ContainerOpen` | `MenuProvider.getDisplayName()`, `Component.getString()`, `BlockEntity.getBlockPos()`, `AbstractContainerMenu.getType()`, `BuiltInRegistries.MENU`, `Registry.getKey` |
| `Server.bossBar` | `ServerBossEvent` and `BossEvent$BossBarColor` / `BossEvent$BossBarOverlay` as above |
| `Server.sidebar` | `MinecraftServer.getScoreboard()`, `Scoreboard`, `Objective.setDisplayName`, `ScoreAccess.set(int)`, `DisplaySlot.SIDEBAR` as above |
| `Player.sidebar` | the four `Clientbound*Objective/Score` packets, `Objective` constructor, `Level.getScoreboard()` as above |
| `Server.blockAt` | `new BlockPos(int, int, int)`, `Level.getBlockState(BlockPos)`, `BlockState.getBlock()`, `BuiltInRegistries.BLOCK.getKey(Block)` |

### Dialog forms for vanilla clients (`Player.showDialog`, needs Arbor 0.8.0)

A form on an unmodified client through the game's own dialog screen. The server builds the dialog object by reflection and
sends it; nothing is registered (no registry entry, no datapack). 26.3 names, all read with `javap -p` on the server jar:

| Use | Game |
|-----|------|
| Show | `ClientboundShowDialogPacket(Holder<Dialog>)` with `Holder.direct(T)`; `ServerPlayer.connection.send(Packet)` |
| Clear | `ClientboundClearDialogPacket.INSTANCE` |
| Dialog | `net.minecraft.server.dialog.MultiActionDialog(CommonDialogData, List<ActionButton>, Optional<ActionButton> exitAction, int columns)`; `CommonDialogData(Component title, Optional<Component> externalTitle, boolean canCloseWithEscape, boolean pause, DialogAction, List<DialogBody>, List<Input>)`; `DialogAction.CLOSE` |
| Body | `dialog.body.PlainMessage(Component, int width)` |
| Inputs | `dialog.Input(String key, InputControl)`; `dialog.input.TextInput(int, Component, boolean labelVisible, String initial, int maxLength, Optional<TextInput$MultilineOptions(Optional<Integer> maxLines, Optional<Integer> height)>)`; `BooleanInput(Component, boolean initial, String onTrue, String onFalse)`; `NumberRangeInput(int, Component, String labelFormat, NumberRangeInput$RangeInfo(float start, float end, Optional<Float> initial, Optional<Float> step))` with the format `options.generic_value` (the string the game's own codec defaults to); `SingleOptionInput(int, List<SingleOptionInput$Entry(String id, Optional<Component> display, boolean initial)>, Component, boolean labelVisible)` |
| Buttons | `dialog.ActionButton(CommonButtonData(Component label, int width), Optional<Action>)`; `dialog.action.CustomAll(Identifier, Optional<CompoundTag>)` (the click sends every input value) |
| Check before sending | `Dialog.DIRECT_CODEC.encodeStart(NbtOps.INSTANCE, dialog)` (an error becomes an `IllegalArgumentException`; the game would otherwise fail to encode on the connection and kick the player) |
| Answer | `ServerboundCustomClickActionPacket(Identifier, Optional<Tag>)`; payload read with `CompoundTag.size()/get(String)`, `Tag.asString()/asNumber()` |

**Answer security.** Each dialog gets a random id `arbor:dialog/<token>/<button number>` (128 random bits from `SecureRandom`). An
answer is used only if: the token exists, belongs to the sending player (the listener's `player` field), has not expired (10
minutes) and has not been answered (the session is removed atomically, so a replay or a double click is dropped); the button
number is one of the spec's; the payload is a compound of at most 64 keys whose values for the spec's inputs are strings or
numbers that pass the same check as the builder (text within `maxLength` and without control characters, toggles `true`/`false`,
numbers finite and inside the range, options one of the declared ids). Everything else is dropped with a log line (the first 8,
then one per 5 seconds). At most 8 dialogs are open per player (the oldest is forgotten), and all go when the player leaves.

**Nothing is saved.** A dialog exists only in the server's memory and the client's open screen. It is not part of the level, the
player data, a scoreboard or a datapack, so a world that has had dialogs shown loads and plays the same without Arbor.
Proof: `scripts/run-test-server.sh` shows a dialog, answers it from the join bot, then stops the server and checks the saved
level for the word `arbor:dialog` and for any `arbor` entry in the dialog-related data (none).

### Entity handles: `Server.entity`, `entitiesNear`, `spawn` and `EntityHandle`

No hook: all reflection on the entity or level object, every name read with `javap -p` on the 26.3 server jar.

- **Lookup.** `Server.entity(uuid)` is `ServerLevel.getEntityInAnyDimension(UUID)` on each level in turn (`MinecraftServer.getAllLevels`);
  `entitiesNear(center, r)` is `EntityGetter.getEntities(Entity, AABB)` (the entity argument null) on the center's level with an
  `AABB(double x6)` box, then a sphere filter on `getX/getY/getZ`. Both include players.
- **Spawn.** `BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier)` (`Identifier.tryParse`), `EntityType.create(Level, EntitySpawnReason)`
  with `EntitySpawnReason.COMMAND`, `Entity.snapTo(x, y, z, yaw, pitch)`, `ServerLevel.addFreshEntity(Entity)`. Empty for an unknown
  id, a type that does not create (null) or a refused add. The spawn does not run `finalizeSpawn`, so mobs have no random variant or gear.
- **Read.** `isAlive`, `getX/getY/getZ/getYRot/getXRot`, `level().dimension().identifier()`, `getCustomName().getString()`,
  `isCustomNameVisible`, `isPersistenceRequired`, `isNoAi`, `isPermanentlyInvulnerable`, `entityTags()` (copied).
- **Write.** `teleportTo(ServerLevel, x, y, z, Set<Relative>, yaw, pitch, boolean)` (the same call as `Player.teleport`; works across
  dimensions), `setCustomName(Component)` (`Component.literal`) and `setCustomNameVisible(boolean)`, `setPermanentlyInvulnerable(boolean)`,
  `addTag` / `removeTag`, and for mobs only `Mob.setNoAi(boolean)` and `Mob.setPersistenceRequired()`.
- **Persistence caveats.** `Mob` has `setPersistenceRequired()` but no way back, so `setPersistent(false)` writes the private
  `Mob.persistenceRequired` field (true is not undone by any game method). Entities that are not a `Mob` never despawn on their own
  (and are not "persistence required" in the game's sense): `setPersistent` and `setAiEnabled` return false and do nothing.
- Proven by `check.sh`: the example mod's `arborentity` command logs each step (`entity test: ...`).

### Holograms (`Server.holograms()`, needs Arbor 0.8.0)

No hook point: every name read with `javap -p` on the 26.3 server jar. A hologram is a text display entity that exists only as
packets, so nothing is added to a level and nothing is saved.

| API | Game |
|-----|------|
| `Holograms.create` (data holder) | `BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier)` (`minecraft:text_display`; `EntityType` has no static constant), `EntityType.create(Level, EntitySpawnReason)`, `EntitySpawnReason.COMMAND`: a detached `Display$TextDisplay` that is never given to a level and only holds the entity data |
| `Hologram.setText` / `billboard` / `background` / `scale` / `shadow` | private setters `Display$TextDisplay.setText(Component)`, `setBackgroundColor(int)`, `getFlags()` / `setFlags(byte)` with `TextDisplay.FLAG_SHADOW`; `Display.setBillboardConstraints(Display$BillboardConstraints)` with `Display$BillboardConstraints.valueOf`; `Display.setTransformation(com.mojang.math.Transformation)` built from `Transformation(Vector3fc, Quaternionfc, Vector3fc, Quaternionfc)`, `org.joml.Vector3f(float, float, float)`, `Quaternionf()` |
| what is sent | `Entity.getEntityData()`, `SynchedEntityData.getNonDefaultValues()` (a new viewer) and `packDirty()` (a change); `ClientboundAddEntityPacket(int, UUID, double, double, double, float, float, EntityType, int, Vec3, double)`, `Vec3.ZERO`, `ClientboundSetEntityDataPacket(int, List)`, `ClientboundRemoveEntitiesPacket(int...)`, `ServerPlayer.connection.send(Packet)` |
| entity ids | `ServerLevel.getNextEntityId()`, the game's own counter (it skips ids in use), so an id cannot collide with a real entity |
| who sees it | `Entity.level()`, `Level.dimension()`, `getX/getY/getZ()` of each player, rechecked every 5 ticks and when a player joins: same dimension, within 48 blocks (dropped past 56); a new player object (respawn) or level (dimension change) is sent it again |

Proof: `scripts/run-test-server.sh` (the join bots decode the add, data and remove packets; the server's level holds no `text_display`;
`scripts/check-world-clean.py` finds none in the saved region and entity files; the plain game loads that world with no warning).

### Pets AI pack: entity events, per-entity data, pathfinding, tameable mobs (needs Arbor 0.8.0)

Hooks: the three `entity_*` rows above (all in `ServerLevel$EntityCallbacks`, found with `javap -p -c`). Other names read with `javap -p` on the 26.3 server jar.

| API | Game |
|-----|------|
| `Events.onEntityLoad` / `onEntityUnload` / `onEntityRemove` | the three hook rows; the facade is `EntityHandle` over the `Entity` (`Entity.getUUID()`, `getType()`) |
| `ModContext.entityData(uuid)` / `knownEntities()` | none: a side file `arbor-data/<mod>/entities/<uuid>.properties` (the same `DataStore` as `playerData`). **Never entity NBT**: removing the mod leaves ordinary vanilla mobs. Deleted by Arbor on `entity_remove`; a stale file (removal while the mod was off) is harmless and listed by `knownEntities()` |
| `EntityHandle.moveTo(Location, speed)` / `stopMoving()` / `moving()` | `Mob.getNavigation()`, `PathNavigation.moveTo(double, double, double, double)` (boolean: a path was made), `stop()`, `isInProgress()`; refused for a non-`Mob` and for another dimension |
| `EntityHandle.tameable()` / `ownerId()` / `setOwner(uuid)` | `TamableAnimal` (wolf, cat, parrot): `getOwnerReference()`, `setOwnerReference(EntityReference)`, `EntityReference.of(UUID)` / `getUUID()`, `setTame(boolean, boolean)`. **The game saves these itself** (`Owner`, tame flag): vanilla data, valid and working without Arbor |
| `EntityHandle.sitting()` / `setSitting(boolean)` | `TamableAnimal.isOrderedToSit()`, `setOrderedToSit(boolean)`, `setInSittingPose(boolean)`; the game saves `Sitting` itself |
| `Hand` / `handType()` | none (maps `InteractionHand.name()`; `hand()` (text) is deprecated, removed in 1.0) |

Proof: `scripts/run-pets-ai-test.sh` (run by `check.sh`): load/unload on a force-loaded chunk, load after a restart, the record deleted after a kill,
a pig walked 8 blocks by `moveTo`, a wolf's own NBT showing `Owner` and `Sitting: 1b`, no `arbor` or mod string anywhere in the saved world
(`scripts/check-world-clean.py`), and the plain game loading the world with no warning with the wolf still owned and sitting.
### Effects: sounds and particles (`Server.effects()`, needs Arbor 0.8.0)

No hook point: every name read with `javap -p` on the 26.3 server jar. Each call is one packet per player; nothing is added to a level.

| Arbor API | Game names |
|---|---|
| `playSound` | `ClientboundSoundPacket(Holder<SoundEvent>, SoundSource, double, double, double, float, float, long)`; the holder is `BuiltInRegistries.SOUND_EVENT.get(Identifier)` for a registered id, else `Holder.direct(SoundEvent.createVariableRangeEvent(Identifier))` (the client looks the id up in its resource packs: custom sounds); `Channel` is `SoundSource` (`MASTER` ... `UI`) |
| `spawnParticles` | `ClientboundLevelParticlesPacket(ParticleOptions, boolean overrideLimiter, boolean alwaysShow, double x3, float xDist, yDist, zDist, float maxSpeed, int count)`; the options are the `SimpleParticleType` from `BuiltInRegistries.PARTICLE_TYPE.getOptional(Identifier)` (a type that is not a `SimpleParticleType` needs options and is refused) |
| ids, delivery | `Identifier.tryParse`, `Registry.get/getOptional(Identifier)`, `ServerPlayer.connection.send(Packet)`; viewers are the players of the dimension within `16 * max(volume, 1)` blocks (sound) or 32 blocks (particles) |

Registry and packet ids the proof bot reads (data generator `registries.json` / `packets.json`): clientbound `sound` 119, `level_particles` 48; `sound_event` `entity.experience_orb.pickup` 622; `particle_type` `flame` 39, `happy_villager` 53. Proof: `scripts/run-test-server.sh` (`/arborfx`, `/arborfxprivate`, `/arborfxbad`; both bots decode the sound and particle packets, the private custom-id sound only reaches one).

### Display models (`Server.models()`, needs Arbor 0.8.0)

No hook point: every name read with `javap -p` on the 26.3 server jar. A model is a group of block and item display entities that exist only as packets (like holograms: never given to a level, never saved). Names used:

| Arbor API | Game names |
|---|---|
| `Models.create` (data holders) | `BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier)` for `minecraft:block_display` and `minecraft:item_display`, `EntityType.create(Level, EntitySpawnReason)`, `EntitySpawnReason.COMMAND`: detached `Display$BlockDisplay` / `Display$ItemDisplay` that only hold entity data; `ServerLevel.getNextEntityId` for the ids |
| block parts | private `Display$BlockDisplay.setBlockState(BlockState)`; `BlockStateParser.parseForBlock(Registry, String, boolean).blockState()` on `BuiltInRegistries.BLOCK` |
| item parts | private `Display$ItemDisplay.setItemStack(ItemStack)` and `setItemTransform(ItemDisplayContext)` with the constants `NONE`, `FIXED`, `GROUND`, `HEAD`, `GUI`; `BuiltInRegistries.ITEM.containsKey(Identifier)`; stacks as for virtual items |
| offset, scale, turn | private `Display.setTransformation(com.mojang.math.Transformation)` built from `Transformation(Vector3fc, Quaternionfc, Vector3fc, Quaternionfc)`, `org.joml.Vector3f(float, float, float)`, `Quaternionf(float, float, float, float)` |
| `Model.interpolation` | private `Display.setTransformationInterpolationDuration(int)`, `setPosRotInterpolationDuration(int)`; the private static accessor `Display.DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID` with `SynchedEntityData$DataValue.create(EntityDataAccessor, Object)` (sent with each change so the client restarts its interpolation) |
| entity data | `SynchedEntityData.getNonDefaultValues()` (a new viewer), `packDirty()` (a change) |
| packets | `ClientboundAddEntityPacket` (11-argument constructor), `ClientboundSetEntityDataPacket(int, List)`, `ClientboundRemoveEntitiesPacket(int...)`, `ClientboundTeleportEntityPacket(int, PositionMoveRotation, Set<Relative>, boolean)` with `PositionMoveRotation(Vec3, Vec3, float, float)`, `Vec3.ZERO` |
| viewers | `ServerPlayer.connection.send(Packet)`, `Entity.level()`, `getX/getY/getZ` (once per check) |

Every part entity sits at the model's origin; its offset, scale and turn live in its transformation, so turning the model or a part is a data change and moving the model is a teleport; both are interpolated by the client. Registry ids the proof bot reads (data generator `registries.json` / `packets.json`): `block_display` 15, `item_display` 73, `teleport_entity` 128.

### Map images (`Server.mapImages()`, needs Arbor 0.9.0)

No hook point: every name read with `javap -p` / `-c` on the 26.3 server jar (details and the design choice: `docs/design-map-images.md`). A picture is a real filled map of the game, locked, so a vanilla client shows it in hand and in item frames with no pack and no mod, and the game itself saves the pixels in `data/minecraft/maps/<id>.dat`: removing the mod leaves a normal map that still shows the picture.

| Arbor API | Game names |
|---|---|
| `MapImages.create` | `ServerLevel.getFreeMapId()` (the game's `MapIndex` counter, so an id is never reused), `MapItemSavedData.createFresh(double, double, byte, boolean, boolean, ResourceKey)` at scale 0 without position tracking, `locked()`, public `colors` (16384 bytes, index x + 128 y), `ServerLevel.setMapData(MapId, MapItemSavedData)`, `SavedData.setDirty()` |
| owner mark | public `MapItemSavedData.centerX/centerZ/scale/locked`: a picture map is locked, scale 0, with a centre beyond the world border built from the mod id's hash (`MapRules`); `Level.getMapData(MapId)`, `MapId(int)` |
| `MapImage.setPixels` | `MapItemSavedData.updateColor(int, int, byte)` (writes only a changed pixel and marks it for every `HoldingPlayer`; the game then sends a `MapPatch` to players holding the map or seeing it in a frame) |
| palette | `MapColor.byId(int)`, public `col`, `NONE`; map byte = id * 4 + shade, shades 180, 220, 255, 135 of 255 (`MapColor$Brightness`, `ARGB.scaleRGB`); the nearest-colour code is `MapPalette` (pure, unit-tested) |
| `MapImage.give` | `Items.FILLED_MAP`, `ItemStack(ItemLike, int)`, `DataComponents.MAP_ID / CUSTOM_NAME / LORE`, `ItemLore(List)`, `Inventory.placeItemBackInInventory` |
| main thread | `BlockableEventLoop.isSameThread()` on the server (a call from another thread throws IllegalStateException) |

How the game treats such a map: `MapItem.inventoryTick` calls `update` only for an unlocked map, so the world never repaints it; a cartography table copies the stack with the same `map_id` (every copy shows the one picture; a redraw changes all of them); scaling needs an unlocked map and locking skips a locked one, so no vanilla step makes a new id from a picture map. Limits: 256 new pictures per mod per run, exactly 128 x 128 pixels, names up to 64 and lore up to 8 lines of 96 characters without control characters. The picture is approximated by the 61 map colours (4 shades each); alpha below 128 stays transparent. No hook points, so no TransformCheck rows.

### Block states, containers, item entities and velocity (conveyor API, needs Arbor 0.8.0)

No hook: reflection, every name read with `javap -public` on the 26.3 server jar. Built for virtual blocks (design A0): a mod puts
a vanilla stand-in block state in the world and keeps its own identity record (the `Conveyors` mod: belts and inserters).

- **Blocks.** `Server.isLoaded(Location)` is `Level.hasChunkAt(BlockPos)`. `Server.blockState(Location)` is
  `BlockStateParser.serialize(Level.getBlockState(pos))` (`minecraft:crimson_button[face=floor,facing=north,powered=false]`,
  properties sorted) and is empty for a chunk that is not loaded; it never loads one (`blockAt` still does).
  `Server.setBlockState(Location, String, boolean onlyIfReplaceable)` parses with `BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,
  string, false).blockState()` and calls `Level.setBlock(pos, state, 3)`. With `onlyIfReplaceable` the old state must pass
  `canBeReplaced()` and the new one `canSurvive(level, pos)` (a button needs a floor), as for a player's placement. A world saved with
  such blocks holds ordinary block states only. Without `onlyIfReplaceable` any block is replaced (a chest's
  contents are lost), so a mod removing its own stand-in should check `blockState` first. Like every world call here, use these on
  the server thread, not from an async task.
- **Chunk surface.** `Server.chunkSurface(dimension, chunkX, chunkZ, kind)` is `ServerChunkCache.getChunkNow(int, int)` (null when the
  chunk is not loaded, so it never loads or generates one; empty then, and for an unknown dimension). For each of the 256 columns it reads
  `ChunkAccess.getHeight(Heightmap.Types, x, z)` (`WORLD_SURFACE` or `MOTION_BLOCKING`, chosen by `ChunkSurface.Kind`; the value is the y of the top block itself, `minY - 1` when the column is empty), `ChunkAccess.getMinY()` (an empty column gives `minY - 1`), `LevelChunk.getBlockState(BlockPos)`,
  `BlockState.getBlock()`, `BuiltInRegistries.BLOCK.getKey(Block)` (block id) and `BlockStateBase.getMapColor(BlockGetter, BlockPos)` with
  `MapColor.id` (0 to 63, as a filled map shows it). The result is a copy (plain arrays and a palette), so any thread may keep it; the
  call itself reads the live chunk, so make it on the server thread. Proven by `check.sh` (command `/arborchunk`): all 256 columns agree with
  `blockState` for both kinds, an unloaded chunk and an unknown dimension give empty, and the log carries ms per chunk for one call against
  512 `blockState` calls.
- **Entities.** `Server.entitiesInBox(dimension, min x/y/z, max x/y/z)` is `Level.getEntities(null, AABB)`. `EntityHandle.velocity()` /
  `setVelocity(Vec3)` are `getDeltaMovement` / `setDeltaMovement`, and `setVelocity` also sends `ClientboundSetEntityMotionPacket(id, vec)` with
  `ServerChunkCache.sendToTrackingPlayersAndSelf`: the game's own entity tracker only sends a motion packet when the velocity changed from the
  last one it sent, but a client moves an item entity by its last velocity and applies friction every tick, so a belt must resend the
  velocity every tick to keep the movement smooth. `onGround()` = `Entity.onGround()`, `ageTicks()` = `Entity.tickCount`, `remove()` =
  `Entity.discard()`. For an `ItemEntity`: `itemStack()` = `getItem()` as an `ItemView` (with `arborId`) and `extendItemLifetime()` =
  `setExtendedLifetime()` (age is set so the item despawns after about 27 minutes instead of 5; saved as the vanilla `Age`).
- **Containers.** `Server.isContainer`, `takeItem`, `insertItem` use what hoppers use: `HopperBlockEntity.getContainerAt(Level, BlockPos)` (a
  double chest is one container), `WorldlyContainer.getSlotsForFace(Direction)` with `canTakeItemThroughFace` for taking, and
  `HopperBlockEntity.addItem(null, Container, ItemStack, Direction)` for inserting (stacking, slot rules: a furnace takes fuel through its sides
  and input through the top, gives its output through `down`). `takeItem` removes up to `count` of one stack with `Container.removeItem`,
  calls `setChanged` and spawns an `ItemEntity(level, x, y, z, stack, 0, 0, 0)` carrying the same `ItemStack` (all components kept); if the
  game refuses to add the entity the items are put back. `insertItem` offers `copyWithCount(n)`, shrinks the entity by what was accepted
  and `discard`s it when empty.
- **Items.** `ItemHandle.drop(Location, count)` builds the virtual stack (as `give` does) and adds an `ItemEntity` with the usual toss.
  `Player.creative()` = `Player.isCreative()`, `Player.sneaking()` = `Entity.isShiftKeyDown()`.
- All of these are default methods that throw "needs Arbor 0.8.0 or later" on an older Arbor. Proven on a real server by the check of
  the Arborworks `conveyors` mod (`check.sh` there builds against this agent): placement through the game, belts moving item entities along
  lines, corners and side-loads, inserters moving items between chests, furnaces and belts with the item counts conserved, and the plain game
  loading the world afterwards.

What the API makes possible, as seen in the real 26.3 client: the [Conveyors mod](https://github.com/Arborworks/conveyors) moves dropped items by velocity along virtual-block belts (`setVelocity`), places its blocks with `setBlockState`, and moves items between chests, belts and furnaces with `takeItem` / `insertItem`.

![Items gliding along a belt](media/conveyors/belt.gif)

![Chest, inserter, belt, inserter, chest](media/conveyors/inserters.png)

![Three belt tiers carrying items](media/conveyors/three-tiers.png)

### Virtual blocks (design A0, phase 1b; Arbor 0.8.0)

**No game name of its own.** Virtual blocks are built only on calls and hooks that are already in this file: `Server.blockState` /
`setBlockState` (above, `BlockStateParser` and `Level.setBlock`), the cancellable `before_block_place`, `before_block_break` and
`block_interact` events (return paths in "Cancellable events"), `ItemHandle.drop` and the tick, world-saved and server-stopping events.
`javap` was rerun on the 26.3 server jar for every class those use; nothing new is touched. The world holds only the vanilla stand-in
block state, so every saved byte is a valid vanilla value (design section 5).

- **Placing.** A virtual item named by `VirtualBlockSpec.item` is used on a block: the game places the stand-in item's block itself (a
  button, a crafter, an emerald block), `before_block_place` tells Arbor, and one tick later Arbor reads the state at the position
  (`blockState`), runs the mod's `onPlace` handler (which can pick the final state or refuse), sets it with `setBlockState` and writes the
  record. A refused placement turns the block back to air and gives the item back to a survival player.
- **Using and breaking.** `block_interact` and `before_block_break` look the position up in the records. A record whose world state no
  longer matches is dropped and the vanilla action goes ahead untouched. Otherwise use goes to `onUse` (which may cancel the vanilla use),
  and a break runs `onBreak` (which may cancel), cancels the vanilla break (so the stand-in's own drop never happens), sets air and
  drops the spec's item with `ItemHandle.drop` (survival; creative only with `dropInCreative`).
- **Stale records.** Compared on every use, break and query, and by a sweep over the loaded chunks (64 records every 10 ticks, so a
  large factory is covered within seconds). A record is stale when the block id differs or a recorded property differs, except those
  the spec lists with `ignoring(...)` (a button's `powered`). A block in a chunk that is not loaded (`blockState` is empty) is not
  judged and the record stays. Stale means dropped and the block left alone (a `/setblock`, a block removed by another mod).
- **Blast-proof and immovable.** A piston that pushed a virtual block would leave a plain stand-in that mines as vanilla, and an
  explosion makes the game drop the stand-in's own item: either launders the block into its stand-in (a dupe whenever the stand-in
  is worth more than the mod's recipe). So `before_explosion` removes every live virtual block from the blocks the explosion destroys
  (`ExplosionEvent.blocks()` edited in place) and `before_piston_move` is cancelled when `moved()` or `destroyed()` holds one (immovable
  like a block entity). A stale record protects nothing; chunks that are not loaded are not judged. Other vanilla ways to destroy a
  stand-in (water washing a button away, a command) still leave a plain stand-in; a mod whose stand-in is worth more than its
  recipe should not rely on that.
- **Identity records.** `arbor-data/<mod>/blocks/<dimension>/r.<rx>.<rz>.json`, one file per 512 x 512 block region, beside the world
  and never in it (the dimension id with `:` replaced by `_`). Format 1:

  ```json
  {"format": 1, "dimension": "minecraft:overworld", "region": [0, 0],
   "blocks": [{"x": 2, "y": -60, "z": 0, "id": "demo:crate", "state": "minecraft:emerald_block"}]}
  ```

  A changed region is rewritten whole to `<file>.tmp`, fsynced, then renamed over the old file (atomic move), about one second after
  the change and again on world save and on stop. A crash (kill -9 included) leaves the old or the new file; a leftover `.tmp` is deleted on
  the next start. An unreadable file is renamed `.bad-<millis>` and reported, never deleted; a record whose id is not this mod's, or
  has a bad field, is counted and skipped. Records of an id the mod no longer defines are kept as they are.
- **Differences from the design text (section 5), on purpose.** Records carry the stand-in state, not the chunk's `LastUpdate` stamp:
  the state match catches every change that leaves a different block, and the stamp would need a hook on the chunk writer. The honest
  residue is the one the design names: a chunk restored from an older backup while the records stay current can hold a plain stand-in
  where a record says "virtual block" with a matching state (a vanilla block gaining mod behaviour, never data loss). The folder is
  `arbor-data/<mod>/blocks/`, next to the mod's other data, not `arbor/<mod>/`.
- **Proof.** `scripts/run-test-vblocks.sh` (real server, scratch worlds only): real use-item-on-block placement, use, break, stale by
  `/setblock` and by a piston, kill -9 during a burst of placements, world copies with and without `arbor-data`, and the mod removed.
  `VirtualBlocksTest` runs the record store and the whole flow against a fake world with no game.

### Virtual items (no hook; design A0)

`context.content()` adds no hook and no registry entry. `ItemAccess` (agent) builds a vanilla stack by
reflection; all names read with javap from the 26.3 server jar (details and how each was verified in
`docs/registries-phase0.md`):

| API | Game |
|-----|------|
| `Content.item(id, ItemSpec)` then `ItemHandle.give(Player, count)` | `BuiltInRegistries.ITEM` + `Registry.containsKey(Identifier)` / `getValue(Identifier)` (a DefaultedRegistry: an unknown key gives air, so `containsKey` first), `Identifier.tryParse(String)`, `new ItemStack(ItemLike, int)` |
| identity: `custom_data.arbor_id` | `DataComponents.CUSTOM_DATA`, `CustomData.of(CompoundTag)`, `new CompoundTag()`, `CompoundTag.putString(String, String)`, `ItemStack.set(DataComponentType, Object)` |
| `ItemSpec.name / customName` | `DataComponents.ITEM_NAME` / `CUSTOM_NAME` with `Component.literal(String)` |
| `ItemSpec.model` | `DataComponents.ITEM_MODEL` (an `Identifier`) |
| `ItemSpec.lore` | `DataComponents.LORE`, `new ItemLore(List<Component>)` |
| `ItemSpec.maxStack` | `DataComponents.MAX_STACK_SIZE` (Integer) |
| `ItemSpec.food / alwaysEdible / eatSeconds / drink / consumeEffect` | `DataComponents.FOOD` and `CONSUMABLE`, each decoded from vanilla component JSON by the type's own `codec()` with `RegistryAccess.createSerializationContext(JsonOps.INSTANCE)` (effects are one `minecraft:apply_effects` entry per effect, duration in ticks) |
| `ItemSpec.useRemainder` | `DataComponents.USE_REMAINDER` (`{"id": item}`, same codec route) |
| `ItemSpec.profileTexture` | `DataComponents.PROFILE` (`{"properties":[{"name":"textures","value":base64}]}`, same codec route); shown when the model is `minecraft:player_head` |

| give | `Player.getInventory()`, `Inventory.placeItemBackInInventory(ItemStack, Prediction)` with `Prediction.SERVER_ONLY` |
| `Content.recipe / shaped / shapeless` | a directory pack under `arbor-packs/<mod>` added in `PackRepository.discoverAvailable()` (hook `packs_discovered`): `new PackLocationInfo(id, Component, PackSource.BUILT_IN, Optional.empty())`, `new PathPackResources$PathResourcesSupplier(Path)`, `Pack.readMetaAndCreate(info, supplier, PackType.SERVER_DATA, new PackSelectionConfig(true, Pack$Position.TOP, false))`; files are vanilla recipe JSON (`minecraft:crafting_shaped` / `crafting_shapeless`), a virtual result carries the components `give` sets |

**Recipes with unknown ids (26.3, javap).** Recipes load as a registry (`RegistryLoadTask`), so one file the game cannot decode stops the whole server ("Failed to load datapacks"). Before a mod's pack is written, `RecipePacks` therefore leaves out, with a log line naming the mod, the recipe and the id, a recipe that has: an ingredient item not in `BuiltInRegistries.ITEM` (or `minecraft:air`, which `Ingredient.CODEC` refuses), a virtual result whose stand-in or use-remainder item is not in `ITEM`, or a consume effect not in `BuiltInRegistries.MOB_EFFECT`. The other recipes still load. If the registry cannot be asked on a game version, nothing is left out (the old behaviour). Tags (`#ns:name`) are not checked: they are not known when `packs_discovered` runs (data packs define them later). `Ingredient.CODEC` only rejects an empty direct list, but `HolderSetCodec.lookupTag` returns an error when the registry's tag lookup has no such tag, so a tag no data pack defines may also stop the load; this was read from the jar and has NOT been run on a server, so a mod should only use tags the game or its own data pack defines.
| `Player.awardRecipes(ids)` | `ServerPlayer.level().getServer().getRecipeManager().byKey(ResourceKey.create(Registries.RECIPE, Identifier))`, then `ServerPlayer.awardRecipes(Collection<RecipeHolder<?>>)` |

**Food on a vanilla client (probe, 2026-12-12).** A paper stand-in with `item_model` `minecraft:player_head` and a
`profile` shows as the head in a plain 26.3 client (no agent), is eaten with right click, feeds, applies its effects and
leaves its remainder: `ARBOR_CLIENT_VANILLA=1 ARBOR_CLIENT_STEPS=scripts/client-steps-food.sh scripts/run-test-client.sh`.

**Models are optional (owner decision, 2026-12-07).** `ItemSpec.model` points at a model in a resource
pack. A client without that pack (the player declined it, or the server pushes none), and every client
after the mod is removed while stacks keep their `item_model`, draws the game's missing-model texture;
the item data stays valid either way. So: a server that uses models should push its pack
(`resource-pack` in server.properties; the real-client check does, see `scripts/run-test-client.sh`), and a
mod may leave `model` unset, so the item looks like its stand-in (with its name and lore) for everyone.
Arbor does not rewrite stacks per player.

`Scheduler` and `DataStore` use no game code: the scheduler runs from `server_tick`; data lives in
`arbor-data/<mod id>/server.properties`, `arbor-data/<mod id>/<name>.properties` (`ModContext.data(name)`) and
`arbor-data/<mod id>/players/<uuid>.properties` next to `mods/`, written through a temporary file and an atomic
rename (`setAll`/`removeAll` change several keys in that one rename). The temporary file is forced to disk (`FileChannel.force`)
before the rename and the folder afterwards where the platform allows, so a power loss leaves the old or the new file. A change
is saved first and only then becomes the store's contents: a save that throws (disk full, no permission) reaches the mod as an
exception and leaves memory and disk as they were (`FileDataStore.commit`). Every call is `synchronized`. A store that becomes empty deletes its file;
`knownPlayers()` lists the player files that hold data.

**Back up `arbor-data/` with the world.** The data lives next to `mods/`, not inside the world folder, so restoring
a world backup (or copying a world to another server) does not roll the mods' data back with it: purses, claims, pet
and belt records then disagree with the world. Copy `arbor-data/` (and `config/`) in the same step as the world.

## Reflection names not listed above

Added by the 1.0 audit ([audit-1.0.md](audit-1.0.md)): game names the agent reflects on that the tables above did not
list. All are read from the 26.3 jars.

| API | Game |
|-----|------|
| `Server.takeItem/insertItem` (`face`) | `Direction.byName(String)` (an unknown face is refused), `Container.getContainerSize()` (a container without `WorldlyContainer` slot rules exposes every slot), `ItemEntity.setItem(ItemStack)`, `ItemStack.copyWithCount(int)`, `Entity.discard()` |
| `Server.setBlockState` | `Level.isInWorldBounds(BlockPos)` (checked with `hasChunkAt` before any change) |
| `EntityHandle.setVelocity` | `Entity.setDeltaMovement(Vec3)`, then `ServerChunkCache.sendToTrackingPlayersAndSelf(Entity, ClientboundSetEntityMotionPacket)` so clients see it at once |
| `Player.dropItem` | `ItemEntity.setPickUpDelay(int)` (40 ticks, so a dropping player does not collect the stack on the next tick) |
| `ExplosionEvent.source()` | `ServerExplosion.getDirectSourceEntity()` |
| `ItemSpec.food`, `consumeEffect`, `useRemainder`, `profileTexture` | `com.google.gson.JsonParser.parseString` (the game's own Gson) parses the component JSON that the type's `codec()` decodes |
| registry gate kick (`Networking`) | `ServerPlayer.hasDisconnected()`: a player who already disconnected is not kicked a second time |

### Client game names not listed above

| API | Game |
|-----|------|
| `ClientEvents.onScreenBuilt` / key handlers that must not run in the chat box | `net.minecraft.client.gui.screens.ChatScreen` (the plain chat box only, not `InBedChatScreen`, whose closing would wake a sleeping player) |
| Arbor's own notices (the Mods screen's server notice; no API) | `SystemToast.add(ToastManager, SystemToastId, Component, Component)`, `Minecraft.toastManager()` |
| `Ui` text node, tooltip, image node | `MultiLineTextWidget`, `Tooltip.create(Component)` + `AbstractWidget.setTooltip`, `ImageWidget.texture(...)` |
| `ClientWorld` surface scan | `LevelChunk.getHeight(Heightmap.Types, int, int)`, `LevelChunk.getMinY()` |

## API types index

Types the other sections never name, with the one line each Javadoc leads with. The Javadoc is the reference; the
machine-readable list of every public type is [api-schema.json](api-schema.json).

| Type | What it is |
|------|------------|
| `WorldSaved` | A full world save finished (autosave, `/save-all`, the stop save); `shutdown` is true for the last one. |
| `AdvancementEarned` | A player completed an advancement (once, when it becomes done). |
| `ChatMessage`, `CancellableChat` | A player's chat message: after (observe) and before (cancellable) it is broadcast. |
| `CancellableBlockEvent` | A player is about to break or place a block; `cancel()` keeps the world as it was (the client is resynced). |
| `ItemUseEvent` | A player used the item in a hand, before anything happens; `cancel()` refuses it. `handType()` is `Hand.MAIN_HAND` or `Hand.OFF_HAND` (`hand()`, the text, is deprecated). |
| `EntityInteract`, `EntityInteractEvent` | A player right-clicked an entity: observe only, and the cancellable one that fires before the entity or the held item reacts. Both fire per hand. |
| `ExplosionEvent` | An explosion is about to change the world: cancel it or remove entries from `blocks()`. |
| `PistonMoveEvent` | A piston is about to push or pull blocks; cancelling makes it fail like one blocked by obsidian. |
| `FireSpreadEvent` | Fire acts on a block; `kind()` is `"ignite"` or `"burn"`. |
| `PlayerMove` | A player is in another block (or dimension) than at the last check (every `Events.MOVE_CHECK_TICKS` ticks); `from()` is empty after joining. |
| `ServerStats` | A snapshot of ticks per second, average tick time, player counts and uptime. |
| `BossBar` | A boss bar vanilla clients show; a mod gets one from `Server.bossBar(String)` and shows it to chosen players. |
| `Box`, `ChunkPos` | A box of blocks (both corners inclusive, any order) and a chunk in a dimension. |
| `CommandArgs`, `CommandHandler` | The named arguments a command ran with (a missing or mistyped one throws), and the function that runs it (its exceptions are caught, logged and reported to the sender). |
| `PermissionProvider` | Decides permission nodes in place of Arbor's default; offered through Java's `ServiceLoader`. |
| `RecipeSpec` | A crafting-table recipe written into a data pack of the mod's own (see Virtual items above). |
| `DialogAnswer` | What a player answered in a `DialogSpec` dialog, already checked against the spec by the agent. |
| `ClientWorld`, `KeyBinding`, `UiLimits` | Client side: a read-only view of the loaded world for maps, a registered key (rebindable in Controls), and the hard limits of a UI tree. |
| `ModDependency`, `ModLogger` | A dependency entry of a mod's metadata (id and optional lowest version), and the logger that writes `[arbor/<mod id>]` lines. |
| `ModelSpec`, `ModelPart` | What a display model is made of: named parts (a block state, a vanilla item or a virtual item) each with an offset, scale and rotation; at most `ModelSpec.MAX_PARTS` parts, names `a-z 0-9 _ -`. |
| `VirtualBlockPlace`, `VirtualBlockUse`, `VirtualBlockBreak`, `VirtualBlockRecord` | The handler arguments of a virtual block (place: choose the final state or refuse; use: before the stand-in reacts; break: Arbor removes stand-in and record and drops the item unless cancelled) and the identity record Arbor keeps in `arbor-data/`. |

## Stopping and reloading

- **`stop` from the console** runs `stopServer`; `server_stopping` fires and its log lines appear.
- **A plain SIGTERM** (tested 12-07 on a real 26.3 server, exit status 143): **no log line at all**
  appears after the signal, not even the game's own "Stopping server", so `server_stopping` lines
  are lost either way. javap shows why it should still save: `net.minecraft.server.Main` registers a
  "Server Shutdown Thread" (`Main$1`) that calls `DedicatedServer.halt(true)`, which clears `running`
  and joins the server thread, whose `runServer` calls `stopServer` on the way out. Whether
  `stopServer` (and so `server_stopping`) completes before the JVM exits was **not proven**: logging
  shuts down too early to show it. Use `stop` from the console (as `check.sh` does); mods should not
  rely on `onServerStopping` for anything that must happen, and `DataStore` writes at once for that reason.
- **`/reload`** builds a new `Commands` object, so `commands_created` fires again and mod commands
  are re-added (the agent's command list is kept). Nothing else is reloaded: mods are not reloaded or
  re-run (`onLoad` runs once per JVM), config files are not re-read, event listeners and scheduled
  tasks stay as they are, and mod data stores keep their state. To change a mod, restart the server.
- **`/arbor reload <mod>`** (level 3 and the console) re-reads that mod's `config/<mod>.properties` and runs its
  `ModConfig.onReload` callbacks and `onConfigChanged`; a file that cannot be read keeps the old values.
  `/arbor settings reload` re-reads the config files and sends the shared values to joined clients
  ([config-scopes.md](config-scopes.md)). A mod that copied a value in `onLoad` sees the change only through those callbacks.

## Client

| Event | Class | Method | Where | Subject |
|-------|-------|--------|-------|---------|
| `client_started` | `net.minecraft.client.Minecraft` | `onGameLoadFinished(GameLoadCookie)V` (private) | method entry | `this` |
| `title_screen` | `net.minecraft.client.gui.screens.TitleScreen` | `init()V` (protected; runs again after a resize) | method entry | `this` |
| `client_tick` | `net.minecraft.client.Minecraft` | `tick()V` | method entry | `this` |
| `chat_received` | `net.minecraft.client.gui.components.ChatComponent` | `addServerSystemMessage(Component)V` and `addPlayerMessage(Component, MessageSignature, GuiMessageTag)V` | method entry | `this`, local 1 (`Component`, read with `getString()`) |
| `screen_changed` | `net.minecraft.client.gui.Gui` | `setScreen(Screen)V` | method entry | `this` and local 1 (the new screen; the old one is `Gui.screen()`); fires `screen_opened` / `screen_closed` listeners with the simple class names |
| `dimension_change` | `net.minecraft.client.multiplayer.ClientPacketListener` | `handleRespawn(ClientboundRespawnPacket)V` | every `return` (only reached on the client thread) | `this`; the agent compares `Minecraft.level`'s dimension with the last one and fires only when it differs |
| `player_list_add` | `net.minecraft.client.multiplayer.ClientPacketListener` | `handlePlayerInfoUpdate(ClientboundPlayerInfoUpdatePacket)V` | every `return` | `this`, local 1 (`newEntries()`: new players' names) |
| `player_list_remove` | `net.minecraft.client.multiplayer.ClientPacketListener` | `handlePlayerInfoRemove(ClientboundPlayerInfoRemovePacket)V` | every `return` | `this`, local 1 (`profileIds()`; names come from the ones `player_list_add` saw) |
| `world_draw` | `net.minecraft.client.renderer.LevelRenderer` | `submitFeatures(LevelRenderState, SubmitNodeCollector, boolean)V` | before its `invokevirtual finalizeGizmoCollection` | `this`; the agent opens `collectPerFrameRenderThreadGizmos()`, mods draw through `WorldCanvas` (the game's `Gizmos`), then it closes the collection |
| `client_stopping` | `net.minecraft.client.Minecraft` | `stop()V` | method entry | `this` |
| `hud_text` | `net.minecraft.client.gui.Hud` | `extractRenderState(GuiGraphicsExtractor, DeltaTracker)V` | before its `invokevirtual extractChat` | `this` and local 1 (`GuiGraphicsExtractor`) |
| `title_screen_built` (internal) | `net.minecraft.client.gui.screens.TitleScreen` | `init()V` | before every `return` (a second hook on the method that has `title_screen`) | `this` |
| `pause_screen_built` (internal) | `net.minecraft.client.gui.screens.PauseScreen` | `init()V` (protected) | before every `return` | `this` |
| `options_screen_built` (internal) | `net.minecraft.client.gui.screens.options.OptionsScreen` | `init()V` (protected) | before every `return` | `this` |
| `join_world` | `net.minecraft.client.multiplayer.ClientPacketListener` | `handleLogin(ClientboundLoginPacket)V` | before its `return` | `this` (the agent passes the `Minecraft` it already knows) |
| `leave_world` | `net.minecraft.client.Minecraft` | `disconnect(Screen, boolean, boolean)V` | method entry | `this` |
| `client_options` (internal) | `net.minecraft.client.Options` | `<init>(Minecraft, File)V` | before its one `invokevirtual load()V` (the last call of the constructor) | `this` (the `Options` being built) |
| `client_language` (internal) | `net.minecraft.client.resources.language.ClientLanguage` | `<init>(Map, boolean)V` (private) | before its `return` | `this` |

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
aload_1, invokestatic ArborBridge.fire, invokevirtual extractChat`; the verifier passes).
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

#### HUD drawing beyond text (`HudCanvas`)

`GuiGraphicsExtractor` (javap, 26.3): `fill(int x0, int y0, int x1, int y1, int color)` (ARGB; the
`RenderPipeline` overloads are not used), `pose()` returning the JOML `Matrix3x2fStack`
(`pushMatrix()`, `popMatrix()` declared on the stack class, `scale(float, float)` inherited from
`Matrix3x2f`) and `Font.width(String)`. Scaled text pushes the pose, scales by `s`, draws at `x/s, y/s`
and pops, the way the game's own scaled text does. `HudCanvas.Anchor` placement (top-left/right,
bottom-left/right, center, with margins) is pure arithmetic on `guiWidth()`/`guiHeight()` and the text
size, in the API (default methods), so it needs no further game names.

#### HUD images, the client world view and feature policies (Arbor 0.7.0)

No new bytecode hook: all three ride on `hud_text` and reflection on the `Minecraft` object (javap, 26.3).

| API | Game names |
|---|---|
| `HudCanvas.image(argb, w, h, x, y, scale)` | `DynamicTexture(Supplier<String>, int, int, boolean)`, `getPixels()` (a `NativeImage`), `NativeImage.setPixel(int, int, int)` (ARGB), `DynamicTexture.upload()`, `close()`; `Minecraft.getTextureManager()`, `TextureManager.register(Identifier, AbstractTexture)` / `release(Identifier)`; drawn with `GuiGraphicsExtractor.blit(Identifier, x0, y0, x1, y1, u0, u1, v0, v1)` |
| `Client.world()` | `Minecraft.level` / `Minecraft.player` (public fields), `Entity.getX/getY/getZ/getYRot`, `Level.getChunk(int, int, ChunkStatus, boolean)` (null when not loaded, `ChunkStatus.FULL`), `ChunkAccess.getHeight(Heightmap.Types, int, int)` (`WORLD_SURFACE`), `getBlockState(BlockPos)`, `BlockStateBase.getMapColor(BlockGetter, BlockPos)`, `MapColor.col` |
| `Client.serverPolicy(key)` | none (the `arbor/caps` channel, below) |

Images: one `DynamicTexture` per mod and slot (`arbor:hud/<mod>/<slot>`), at most 4 slots per mod, each at most 256x256,
scale 1 to 8. The texture is created on the first draw, recreated when the size changes, and the pixels are uploaded
only when they differ from the last upload. Bad sizes, a null or short array, a bad scale or slot throw
`IllegalArgumentException`. The world view reads loaded chunks only and only the top surface (the `MapColor` of the
highest block that has one), within 256 blocks of the player: no caves, no underground, no entities, so it gives no
X-ray. Unloaded or out of range columns give 0.

Policies: the server's `arbor/caps` reply stays `ui=<n>` (an Arbor 0.6.x peer reads only the first 256 characters of it, so
nothing else rides on it). The policies follow on their own channel, `arbor/policy`: `p.<key>=<value>,...` (key and value
`[a-z0-9_.-]{1,24}`, at most 16, message at most 1024 bytes). It is sent after every caps reply and, from the server
thread, again to every Arbor player when a policy changes; a 0.6.x peer has no listener for it and ignores it. Old and new
peers therefore keep agreeing on server screens however many policies are set.

### Client keys (`ClientEvents.registerKey`)

26.3 (javap): `Options.keyMappings` is a `public final KeyMapping[]`, built near the end of the `Options`
constructor by `Stream.of(...).flatMap(...).toArray(...)` and stored with `putfield keyMappings`; the
constructor's last two steps are `syncWrites = ...` and `this.load()`. `load()` and `save()` walk
`keyMappings` (options.txt entries `key_<name>`), and the Controls screen (`KeyBindsList`) lists it by
`KeyMapping.getCategory()`. So the `client_options` hook goes right before `load()`: the agent builds one
`KeyMapping(String name, InputConstants.Type, int code, KeyMapping.Category)` per mod key (the constructor
registers it in the game's own key tables, so key presses reach it like any other key), makes a copy of
the array with them appended, and writes it back to the final field by reflection (`setAccessible`). `load()`
then restores a rebound key from options.txt, and `save()` writes it back, with no further code.

- Key names: `InputConstants.getKey(String)` takes the game's own names (`key.keyboard.right.bracket`; found
  by javap of `InputConstants$Type.<clinit>`, which `addKey`s `key.keyboard.a ... key.keyboard.f24 ...`);
  the API's `"RIGHT_BRACKET"` becomes that. An unknown name leaves the key unbound (`InputConstants.UNKNOWN`)
  with a log line. Note the game's numeric codes are SDL-style (`KEYCODE_A = 97`, `KEYCODE_F5 = 1073741886`),
  not GLFW's; the int overload takes the game's value, names are the portable form.
- Category: `KeyMapping.Category.register(Identifier)` (throws when registered twice, so one per mod+heading);
  `Category.label()` is `Component.translatable(id.toLanguageKey("key.category"))`.
- Labels: names and categories are translation keys (`key.arbor.<mod>.<id>`). `ClientLanguage` keeps them in
  a private final `storage` map (a `Map.copyOf`); the `client_language` hook replaces that map with a copy that
  also holds the mod labels (`putIfAbsent`: a language never loses its own entries).
- Presses: each client tick the agent calls `KeyMapping.consumeClick()` (what the game's own keys use) on
  each mod mapping and runs the callback once per click. With a screen open, `KeyboardHandler.keyPress` hands the key to
  `Screen.keyPressed` first (javap), so mod keys are meant for use in the world; the API says so.
- Registration must happen in `onLoad` (before `Options` exists); a later call throws.

### Client output and mod screens

- `Client.showMessage`: `Minecraft.gui` (public final `Gui`) -> `Gui.hud` (public final `Hud`) ->
  `Hud.getChat()` -> `ChatComponent.addClientSystemMessage(Component)`; the text is `Component.literal(String)`.
- `Client.showActionBar`: `Hud.setOverlayMessage(Component, boolean animate)`.
- Threading: calls from the client thread run at once; from another thread they go through
  `BlockableEventLoop.execute(Runnable)` (`Minecraft`'s executor).
- `Client.openScreen(UiScreen)` (U1a, docs/ui.md): the same generated `ArborModScreen`; its `init()` rebuilds the widgets
  from the node tree. Layouts are `LinearLayout.vertical()/horizontal()` (`spacing(int)`, `addChild`, `defaultCellSetting()`
  with `LayoutSettings.alignHorizontallyCenter()`), `GridLayout` (`spacing`, `addChild(T, row, col)`), `FrameLayout`
  (`setMinDimensions`, `addChild`), `SpacerElement(int, int)`; widgets are `StringWidget`, `Button`, `EditBox`
  (`setHint`, `setResponder`, `setValue`, `setMaxLength`); a tree taller than the window goes in a `ScrollableLayout`.
- `UiCanvas` (U2a, docs/ui.md): the generated `ArborModScreen` also overrides `Screen.extractRenderState(GuiGraphicsExtractor, int,
  int, float)`, calls super, then fires the internal `screen_draw` hook (no hook-table entry). Drawing uses
  `GuiGraphicsExtractor.fill/fillGradient/outline/text(Font, String, x, y, color, shadow)/item(ItemStack, x, y)/
  blit(RenderPipeline, Identifier, x, y, u, v, w, h, regionW, regionH, texW, texH)` with
  `RenderPipelines.GUI_TEXTURED`, `Identifier.parse`, `BuiltInRegistries.ITEM` and `pose().pushMatrix/translate/scale/popMatrix`.
- `UiCanvas` pose and clips (U2b): `GuiGraphicsExtractor.enableScissor(int,int,int,int)`/`disableScissor()` (`ScissorStack.push` intersects with
  the previous scissor; the rectangle is transformed by the pose, so a rotated clip is its bounding box),
  `pose().translate(float,float)/scale(float,float)/rotate(float)`, and the local player model through the public static
  `InventoryScreen.extractEntityInInventoryFollowsMouse(GuiGraphicsExtractor, x0, y0, x1, y1, scale, yOffset, mouseX, mouseY,
  LivingEntity)` with `Minecraft.getInstance().player`. All names are in `TransformCheck`'s client list.
- UI tree widgets (U1b, docs/ui.md): `Checkbox.builder(Component, Font).selected(boolean).onValueChange(Checkbox.OnValueChange).build()`
  (`onValueChange(Checkbox, boolean)`, a `Proxy`), `CycleButton.builder(Function, T).withValues(Collection).create(x, y, w, h, Component,
  CycleButton.OnValueChange)` (`onValueChange(CycleButton, T)`), `ItemDisplayWidget(Minecraft, x, y, w, h, Component, ItemStack,
  boolean, boolean)` with a stack from `BuiltInRegistries.ITEM.getValue(Identifier.tryParse(id))`, `AbstractWidget.active`
  (a selected tab button is inactive) and `setMessage(Component)`. `AbstractSliderButton` is abstract (`updateMessage()`,
  `applyValue()`, protected `value` and `setValue(double)`), so the agent generates `ArborSlider` beside it
  (`SliderClassGenerator`): the constructor stores two `Consumer` fields before calling `super(x, y, w, h, Component,
  double)`, `updateMessage()` and `applyValue()` call them, and `arborValue()`, `arborRaw(double)`, `arborSet(double)` give
  reflection access to `value`/`setValue`. TransformCheck verifies the class against the client jar.
- `Client.openScreen(ModScreen)`: `Gui.setScreen(Screen)` (what `Minecraft.setScreenAndShow` calls; `null`
  closes), `Gui.screen()` to know whether the current screen is a mod screen (`closeScreen` only closes those).
  `Screen` is abstract with a protected `Screen(Component)` constructor and an empty protected `init()`;
  the final `Screen.init(int, int)` calls `rebuildWidgets()` -> `clearWidgets()` + `init()` on every open and
  resize, so widgets must be added from `init()`. The API is game-type-free, so the agent generates the
  subclass at runtime with `java.lang.classfile` (`ScreenClassGenerator`):
  `public final class net.minecraft.client.gui.screens.ArborModScreen extends Screen { <init>(Component) {
  super(title) } protected void init() { ArborBridge.fire("screen_init", this) } }`. It is defined with
  `MethodHandles.privateLookupIn(Screen.class, lookup()).defineClass(bytes)`: same package and loader as
  `Screen`, nothing written to disk, the game jar untouched. The `screen_init` (and `screen_removed` from `removed()`, used to release image textures) handler then adds plain game
  widgets by reflection: `new StringWidget(x, y, w, h, Component, Font)` per line of text (`Screen.font`,
  `Font.width(String)`, `Font.lineHeight`, `Screen.width/height` give the layout), and
  `Button.builder(Component, Button.OnPress).bounds(x, y, w, h).build()` per button, with `OnPress` as a
  `java.lang.reflect.Proxy` (a single method `onPress(Button)`), through the protected
  `Screen.addRenderableWidget`. Escape closes it (the game's own `Screen.keyPressed`). All of these names
  are checked by `TransformCheck client` ("client API reflection names").

### Mods screen, Mods button, config screens, join/leave (lane I)

- The Mods button: `TitleScreen.init()V` and `PauseScreen.init()V` (protected, called by the final
  `Screen.init(int, int)` after `clearWidgets()` on every open and resize) build the vanilla widgets; a hook
  before each method's `return` runs after they exist, and the agent adds one plain `Button`
  (`Button.builder(Component, OnPress).bounds(x, y, w, h).build()` through `Screen.addRenderableWidget`, the
  same path as mod screen buttons) at GUI (4, 4), 60x20, top-left. Neither screen has a widget there at the
  harness size (854x480, GUI scale 2): the title screen's menu starts at `height / 4 + 48`, the pause menu's
  title is centered; checked by screenshot (`scripts/client-steps-mods-screen.sh`). The pause screen only
  builds its menu when `PauseScreen.showsPauseMenu()` is true; the button is skipped otherwise.
- The Mods screen is an ordinary `ModScreen` built on each open: client mods (name, version, id; the version
  is `ArborMod.version()` or the jar manifest's `Implementation-Version`), the mods that were found but not
  loaded (`ModRegistry.notLoaded`, fed from the loader's "mod X not loaded: why" lines and onLoad crashes), an
  "Open mods folder" button (`com.mojang.blaze3d.Blaze3D.openPath(Path)`, the call the resource pack screen
  uses in 26.3), the server's mods (the list of its
  `arbor/hello` payload, see Network; "not connected to an Arbor server" otherwise) and a "Configure" button
  per mod that called `ClientEvents.registerConfigScreen`, or that has a config file and no screen (see below).
- Scrolling (round 3): a `ModScreen` whose rows (text, fields, buttons) do not fit the window is laid out with
  `LinearLayout.vertical()` (`spacing`, `defaultCellSetting().alignHorizontallyCenter()`, `addChild`) inside
  `ScrollableLayout(Minecraft, Layout, int maxHeight)` (`arrangeElements`, `setX`, `setY`, `getWidth`, `visitWidgets`; its
  `Container` is an `AbstractContainerWidget` / `AbstractScrollArea`, so the mouse wheel and the scroll bar come from the game).
  Footer buttons (Done, Save, Back) are plain `Button`s under it. A screen that fits keeps the old absolute layout.
  Names from `javap -p` on the client jar: `ScrollableLayout`, `ScrollableLayout$Container`, `AbstractScrollArea`,
  `LinearLayout`, `LayoutSettings`, `Layout.visitWidgets`.
- Generated config screens: a mod that has a config file and registered no screen gets "Configure <name>" with one `EditBox`
  per property (`EditBox(Font, int, int, int, int, Component)`, `setValue`, `setMaxLength`, `setResponder(Consumer<String>)`)
  under a `StringWidget` label, and Save / Back footer buttons. Save writes `config/<id>.properties` (temp file and move,
  `PropertiesConfig`) and calls `ArborMod.onConfigChanged(ModConfig)`. The game types are only in `ClientScreens`.
  Real-client proof: `scripts/client-steps-mods-scroll.sh` (12 client mods, wheel scroll, edit and Save, the file and the
  mod's log line are asserted), screenshots `30-` to `35-`.
- Closing a mod screen returns to the screen that was open when it was opened (`Gui.screen()` before
  `Gui.setScreen`), so Done goes back to the pause menu or title screen, Close on a config screen back to the
  Mods list; Escape still closes to the game (the game's own `Screen.keyPressed`).
- `join_world`: `ClientPacketListener.handleLogin(ClientboundLoginPacket)V` builds the `ClientLevel`, calls
  `Minecraft.setLevel`, creates the `LocalPlayer` and at its end finishes the join; the hook is before its
  `return`. It also runs when the server restarts the session (`handleConfigurationStart` ->
  configuration -> login again), without a leave in between; dimension changes go through `handleRespawn`
  and do not fire it.
- `leave_world`: `Minecraft.disconnect(Screen, boolean, boolean)V` is the teardown every disconnect ends in
  (`disconnectFromWorld` from the pause menu's Disconnect, `disconnectWithSavingScreen` from the death screen,
  `ClientCommonPacketListenerImpl.onDisconnect` for kicks and lost connections, via the two-argument
  overload). `Minecraft.clearClientLevel(Screen)` was tried first and is NOT it: javap shows its only caller
  is `ClientPacketListener.handleConfigurationStart`, and a real run did not fire it on Disconnect. Since
  `disconnect` also runs with no world (the connect screen's cancel), the agent fires the event only after a
  `join_world`.
- Offline proof: `TransformCheck client` runs the real transformer on every hook above and the verifier on
  the result; its reflected-name list gained `PauseScreen.showsPauseMenu`, `GuiGraphicsExtractor.fill/pose/
  guiWidth/guiHeight`, `Matrix3x2fStack.pushMatrix/popMatrix` and `Matrix3x2f.scale`. `DispatchSmokeTest`
  checks the anchor arithmetic, the scaled-text call sequence, join/leave, the mod info lines and the
  example config screen against stand-ins.
- Real-client proof: `scripts/client-steps-mods-screen.sh` (run by check.sh after the keys steps through
  `scripts/client-steps-all.sh`): HUD anchors screenshot, pause menu with the Mods button, the Mods screen with
  the server's mod, Configure -> the example config screen -> Close -> Done -> pause menu, Disconnect ->
  `left the world or server` -> multiplayer list -> Back -> title screen with its Mods button -> Mods screen
  without a server. Screenshots `20-` to `27-`.

- Offline proof (keys): `TransformCheck client` runs the real transformer on `Options.<init>` and
  `ClientLanguage.<init>`, runs the JDK verifier on the generated `ArborModScreen` against the real client jar,
  and checks every reflected name exists with the expected descriptor. `DispatchSmokeTest` runs the key,
  language, chat and action-bar paths against stand-in classes with the game's names (`test/src-fakes`).

## Network (both sides)

Custom payload packets carry an `Identifier` and bytes. 26.3 decodes an id it does not know as
`net.minecraft.network.protocol.common.custom.DiscardedPayload` (a record holding only the id) and both
sides then ignore it, so vanilla clients and servers never act on Arbor traffic. Arbor keeps the bytes
for ids in its own namespace (`arbor:<channel>/<session>-<n>`) and writes them when it sends one.

| Event | Class | Method | Where | Subject |
|-------|-------|--------|-------|---------|
| `registries_open` (internal) | `net.minecraft.core.registries.BuiltInRegistries` (server and client jars, identical) | `freeze()V` (private static, no arguments; `bootStrap()` = `createContents()`, `freeze()`, `validate(REGISTRY)`) | method entry: every registry is filled, none is frozen yet | none: the **hooked class as a class constant** (`HookPoint.NONE` as the subject slot), whose loader reaches the game classes. The agent registers mod items here (`Item$Properties`, `Item(Properties)`, `Registry.register`), once. Verified by javap -c on both jars, TransformCheck on both, and a real run (item id 1658) |
| `payload_decoded` (internal) | `DiscardedPayload` | `lambda$codec$1(ILnet/minecraft/resources/Identifier;Lnet/minecraft/network/FriendlyByteBuf;)L...DiscardedPayload;` (the decoder of `DiscardedPayload.codec(id, max)`) | before its `invokevirtual FriendlyByteBuf.skipBytes` (after the `readableBytes <= max` check), so the bytes are still readable | locals 1 (`Identifier`) and 2 (`FriendlyByteBuf`) |
| `payload_encode` (internal) | `DiscardedPayload` | `lambda$codec$0(L...DiscardedPayload;Lnet/minecraft/network/FriendlyByteBuf;)V` (the encoder; vanilla: a bare `return`) | method entry | locals 0 and 1 |
| `payload_to_server` (internal) | `net.minecraft.server.network.ServerGamePacketListenerImpl` (play) and `ServerCommonPacketListenerImpl` (configuration) | `handleCustomPayload(ServerboundCustomPayloadPacket)V` (both a bare `return` in 26.3; the play class overrides the common one) | method entry | `this` and local 1 |
| `payload_to_client` (internal) | `net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl` | `handleCustomPayload(ClientboundCustomPayloadPacket)V` | method entry (it returns at once for a `DiscardedPayload`, before `ensureRunningOnSameThread`) | `this` and local 1 |

Size limits from the packet codecs' fallback (`lambda$static$0`): `DiscardedPayload.codec(id, 32767)`
serverbound, `1048576` clientbound. Sending: `Identifier.parse`, `new DiscardedPayload(Identifier)`,
`new ServerboundCustomPayloadPacket(payload)` / `new ClientboundCustomPayloadPacket(payload)`,
`ServerPlayer.connection` + `ServerCommonPacketListenerImpl.send(Packet)` / `Minecraft.getConnection()` +
`ClientPacketListener.send(Packet)`. Received payloads are handed to mods on the game thread
(`BlockableEventLoop.execute(Runnable)` on the server / the `Minecraft` instance). Handshake: the server
sends `arbor/hello` (its mod list) on join; an Arbor client answers with its own; only then is a player
`hasArbor`. After that, capabilities go on `arbor/caps` (client `ui=1`, server answers `ui=<agreed>`; internal, used by
server-driven screens, docs/design/ui-track.md section 3.3); peers that do not know it ignore it. Proven on the real server and the real client (`scripts/run-test-client.sh`: hello both ways,
ping, pong shown on the HUD); the scripted vanilla-protocol bot is never taken for an Arbor client.

## How a hook reaches a mod

1. `-javaagent:arbor-agent.jar` runs `ArborAgent.premain` before the bundler's `main`. The agent
   manifest's `Boot-Class-Path` puts `arbor-bridge.jar` on the bootstrap class path.
2. The agent loads `mods/*.jar` with `ServiceLoader` and calls each mod's `onLoad`.
3. `HookTransformer` (JDK `java.lang.classfile`) rewrites the hooked methods as their classes load,
   adding `ArborBridge.fire(event, subject[, second])` (or `if (ArborBridge.cancel(...)) return ...;`
   for cancellable hooks; several hooks may share a method). Stack maps are recomputed using the game's own loader
   as a resource source. On any error the class loads unchanged and a line is logged.
4. `ArborBridge` (bootstrap, java.base only) forwards to the agent's `EventBus`, which calls the mod
   listeners and catches anything they throw.

Why the bootstrap class path: the bundler creates the game's `URLClassLoader` with parent =
the system loader's parent (the platform loader), so the agent jar on the application class path
is invisible to game classes.

## Server statistics (`server.stats()`)

No hook: read on demand from `MinecraftServer` (all public, `javap -p`): `getAverageTickTimeNanos()` (mean of the last
100 tick times; `mspt`), `getTickTimesNanos()` (the 100-entry ring, `long[]`) with `getTickCount()` (the newest 20
entries give `tps = min(tickrate, 1000 / max(mean ms, 1000 / tickrate))`), `tickRateManager().tickrate()`,
`getPlayerList().getPlayerCount()` / `getMaxPlayers()`. Uptime is counted by Arbor from `server_started`.

## Registered items (design A1)

**Experimental, opt-in.** A mod must put `experimental=registries` in its `arbor-mod.properties`; without it
`registerItem` throws. Each registration logs a WARN. Since the stand-in work (below) removing the mod no longer
deletes the items: the plain game keeps them as stand-ins. The flag stays until every kind of save is proven
(per-player statistics and advancements keyed by item id are not covered). Virtual items (`content().item`) need
no registry entry and no client mod; prefer them unless a real registry entry is needed.

Mods call `context.content().registerItem(id, spec)` in `onLoad`; the agent registers them at `registries_open`,
sorted by id, on whichever side the mod loads on. Game names (javap, both jars): `Item$Properties.<init>/setId/
stacksTo`, `Item.<init>(Item$Properties)`, `ResourceKey.create`, `Registries.ITEM`, `Registry.register(Registry,
ResourceKey, Object)`, `MappedRegistry.getId`, `ClientLanguage.storage` (item name translations). The
`arbor/registry` payload (server sends the sorted id list on join, the client answers with its own) lets the server
remove a player who lacks the same items; `-Darbor.registry.grace-ticks=N` sets the wait (default 100, `<= 0` off),
removal is `ServerGamePacketListenerImpl.disconnect(Component)` (public, inherited from
`ServerCommonPacketListenerImpl`). Findings and runs: `docs/registries-phase0.md`, "Phase 2-4".

### Lossless registered items (stand-ins)

A stack of a registered item is **written** as its `ItemSpec.standIn` (a vanilla item; required, must be
`minecraft:<item>`, checked by `registerItem` and again against the real registry at `registries_open`, where a bad
one refuses that item with a log line) and **read** back as the registered item. Result: with the mod, nothing
changes for the player; without it, the plain game loads the world with ordinary stand-ins (named like the item)
and no warning, and a later run with the mod turns them into registered items again.

What is written for a stack (item R, patch P = its components relative to R's defaults): the stand-in item, the
same count, patch P, plus `custom_data.arbor_reg = "<mod>:<name>"` (merged into the stack's own custom_data),
`item_name` = the spec's name (unless P sets or removes `item_name`) and `max_stack_size` = R's value (unless P
sets or removes it; a stand-in with a smaller stack size must still hold the count). Reading reverses exactly that:
the added key, and an `item_name` / `max_stack_size` that still equals what was added, are dropped, and the rest of
the patch is applied to R's own defaults. A stand-in whose `arbor_reg` names an item this run does not have (mod
removed, item gone) stays a stand-in.

**Where (verified with javap on the 26.3 server and client jars):** every save the game does goes through two
record codecs, `ItemStack` (`MAP_CODEC` = `MapCodec.recursive`, built by `ItemStack.lambda$static$1(RecordCodecBuilder$Instance)`:
`group(Item.CODEC_WITH_BOUND_COMPONENTS.fieldOf("id").forGetter(ItemStack::typeHolder), count, DataComponentPatch.CODEC
.optionalFieldOf("components").forGetter(lambda$static$2)).apply(ItemStack::new)`) and `ItemStackTemplate`
(`lambda$static$0`, the same three fields; used by `ItemContainerContents`, bundles and other nested stacks).
`ItemStackWithSlot`, inventories, `ContainerHelper`, item entities, frames and equipment all delegate to them. Three
hook kinds, new in this change:

| Hook | Class / method | Where | What |
|------|----------------|-------|------|
| `item_codec_holder` (`WRAP_INDY`, n=0) | `ItemStack.lambda$static$1`, `ItemStackTemplate.lambda$static$0` | right after the first `invokedynamic` (the "id" getter `Function`) | `ArborBridge.wrapFunction` swaps in a function that returns the stand-in's holder for a registered item's holder |
| `item_codec_patch` (`WRAP_INDY`, n=2) | same two methods | after the third `invokedynamic` (the "components" getter) | the wrapper returns the patch described above |
| `item_codec_decode` (`REWRITE_ARGS`, slots 1 and 3) | `ItemStack.<init>(Holder, int, DataComponentPatch)`, `ItemStackTemplate.<init>(same)` | entry, before `this(...)`; these are the constructors the codecs call (`ItemStack::new` / the record constructor, `invokedynamic` n=3) | `ArborBridge.rewriteArgs` changes the holder and patch of a stand-in carrying `arbor_reg` |

Why this and not the earlier idea (replace `ItemStack.MAP_CODEC` during class initialization by a generated
`MapCodec`): the codec is built by two lambdas whose getters are plain `Function`s, so wrapping those is a few
instructions per method and leaves the codec object, its fields, `DataResult` handling and the data fixer path
as the game made them; no generated class, no class-init ordering. The component-patch mismatch of that
analysis is solved by writing P unchanged (relative to R) and adding only what the stand-in needs on top, so
reading is exact. The network codecs (`ItemStack.STREAM_CODEC`, numeric ids) and ordinary `new ItemStack(...)`
are not touched: a stand-in only exists in serialized form. Cost: a registered-holder identity lookup per
encoded stack and per `ItemStack(Holder, int, patch)` construction, nothing when no item is registered.
The class-file API verifier needs the DataFixerUpper jar for these methods (`check.sh` adds the client's copy
to the server verifier libs, like fastutil).

*Proven on the real 26.3 server* (`scripts/run-test-registry.sh`): player inventory (plain, and with `custom_name` +
own `custom_data`), ender chest, chest, a shulker box **inside** a chest holding the item (nested), barrel, shulker
box block, shulker box item, dropped item entity, item frame. Round trip with the mod: each is a registered item
again (an item predicate, which matches only the real registry item), components exactly intact. Mod removed: all
are stand-ins, none dropped, no `WARN`, `Unknown registry key`, `Serialization errors` or exception. Mod re-added
on the plain game's save: registered items again.

**Not covered (loud):** per-player statistics and advancement/recipe-book data that name an item id are not
rewritten (not measured on the plain game); data packs that mention a registered item by id (recipes, loot) still
name the registered id; mobs' equipment and villager inventories use the same codecs but were not run; a stack
written by *another* mod's own serializer (not the item codecs) is outside this.

### Login-phase registry gate

A server with registered items asks every connecting client for its list **during the configuration phase**, and
refuses a client whose answer is missing or different before the player is placed in the world, so before any
inventory, item entity or container is sent (the in-game gate of `arbor/registry` after join stays as a second
line for clients that got through). Names (javap, server jar): `ServerConfigurationPacketListenerImpl.startConfiguration()V`
(its first statement sends the brand `ClientboundCustomPayloadPacket`, so a custom payload may go out at its entry),
`handleConfigurationFinished(ServerboundFinishConfigurationPacket)V` (the client leaving configuration; it is
followed by `PlayerList.canPlayerLogin` and the placement that sends the inventory), inherited
`ServerCommonPacketListenerImpl.send(Packet)` and `disconnect(Component)`; client: `ClientConfigurationPacketListenerImpl`
extends `ClientCommonPacketListenerImpl`, whose `handleCustomPayload(ClientboundCustomPayloadPacket)` is already hooked
(`payload_to_client`) and public `send(Packet)`.

| Hook | Class / method | Where | What |
|------|----------------|-------|------|
| `config_started` | `ServerConfigurationPacketListenerImpl.startConfiguration()V` | `ENTRY` | send `arbor/registry` (sorted ids) on the listener |
| `before_config_finish` | `ServerConfigurationPacketListenerImpl.handleConfigurationFinished(...)V` | `CANCEL_ENTRY` | if the listener has not answered the same list: `disconnect(Component)` and skip the method |

The answer is read by the existing `payload_to_server` hook (a configuration listener has no `player`, so it is
kept per listener), and the Arbor client answers from `payload_to_client` on the configuration listener at once
(its game-thread machinery does not exist yet). Same switches as the in-game gate: nothing happens when no item
is registered, `-Darbor.registry.grace-ticks <= 0` turns it off. A vanilla client never answers, so it is refused
at the end of configuration with "This server needs the Arbor client with its registered items (...)".
*Proven* (`scripts/run-test-registry.sh` stage 6, vanilla-protocol bot): the server logs `refusing ArborBot at login,
before any item is sent`, the bot receives the message, no `logged in`/`joined the game` line, no inventory packet; the
real Arbor client run (`client-steps-registry.sh`) still joins.

## Registered blocks (EXPERIMENTAL)

Same opt-in (`experimental=registries`) and window as registered items. `context.content().registerBlock(id, BlockSpec)`
in `onLoad`; at `registries_open`, after the items and in sorted id order, the agent: builds `BlockBehaviour$Properties.of()`
then `setId(ResourceKey)` and `strength(float, float)`; `new Block(Properties)` (its constructor needs the unfrozen
registry, like `Item`); `Registry.register(BuiltInRegistries.BLOCK, key, block)`; then repeats the last step of the
`Blocks` static initializer for its own block, `Block.BLOCK_STATE_REGISTRY.add(state)` and `BlockState.initCache()` for
each of `block.getStateDefinition().getPossibleStates()` (first mod state id = 35723, the vanilla state count); then
registers `new BlockItem(block, new Item$Properties().setId(itemKey).useBlockDescriptionPrefix())` under the same id
and calls `registerBlocks(Item.BY_BLOCK, item)` as the game does for its own block items. The `arbor/registry` list
gains a `block <id>` entry per block. All names from `javap` on the 26.3 server jar (the client has the same classes).
**Removing the mod:** the plain game loads the world and replaces only the unknown block with air; see
`docs/registries-phase0.md`, "Phase 0 for blocks". Not supported: block entities, custom shapes or sounds, loot
tables (the block drops nothing), tags, recipes.

## Phase 0 for blocks: javap scans and probes (26.3, A-1)

Gate for phase 1b (A0 virtual blocks). Method: `javap -c -p` on the classes of
`META-INF/versions/26.3/server-26.3.jar` (the Mojang 26.3 server jar), grepping constant pools for the symbol and
reading the calling method. Companion to `docs/registries-phase0.md` (measured behaviour B1-B9).

**Where a block-state id is written or read (`Block.BLOCK_STATE_REGISTRY` and `Block.getId` / `Block.stateById`).**

| Symbol | Users (class: method) | What it means for A0 |
|--------|-----------------------|----------------------|
| `BLOCK_STATE_REGISTRY` | `PalettedContainerFactory.create`, `ClientboundBlockUpdatePacket` (handle), `ClientboundSectionBlocksUpdatePacket` (read), `ClientboundAddTransientBlockPacket` (read, write), `BlockParticleOption.streamCodec`, `EntityDataSerializers` (block-state serializers), `Blocks.<clinit>` (fills it) | These are the only direct readers of the id map. The chunk palette (`PalettedContainerFactory`) and every block-update packet go through it. A stand-in is a vanilla state, so every id written is an id the vanilla client knows. |
| `Block.getId(BlockState)` | `ClientboundSectionBlocksUpdatePacket.write`, `EntityDataSerializers$2.encode` (optional block state), `FallingBlockEntity.getAddEntityPacket`, and these callers (by their names, break and destroy effects that pass a state id as event or entity data): `AbstractBedBlock.playerWillDestroy`, `DoublePlantBlock.preventDropFromBottomPart`, `PowderSnowBlock.pickupBlock`, `TurtleEggBlock` (2 callers), `BrushableBlock.onBrokenAfterFall`, `BrushableBlockEntity.brushingCompleted`, `CarvedPumpkinBlock.clearPatternBlocks`, `BreakDoorGoal.tick`, `EatBlockGoal.tick`, `Fox.tick`, `Rabbit$RaidGardenGoal.tick`, `Turtle.aiStep`, plus the data report `BlockListReport` | About fifteen call sites send a state id outside chunk data (break effects, falling blocks, entity data); the exact packet each uses was not traced here. All use the state the world holds, which for A0 is the stand-in. Nothing here needs to change for A0. For A1 (a state with a mod-only id) every row above would leak an id the client cannot decode. |
| `Block.stateById(int)` | `FallingBlockEntity.recreateFromPacket`, `EntityDataSerializers$2.decode` | Client side decoding; irrelevant to the server. |

Conclusion: A0 is safe against all of these because the stand-in is always a real vanilla state. The scan also shows
why A1 stays experimental: its mod ids would have to be substituted at each of the rows above, not only in chunk data.

**`PalettedContainer.write`.** `PalettedContainer.write(FriendlyByteBuf)` acquires the container lock, then calls
`PalettedContainer$Data.write(buf, Strategy.globalMap())`. `globalMap()` is the id map (`BLOCK_STATE_REGISTRY` for
blocks). The data is written through whichever palette is in use (`SingleValuePalette`, `LinearPalette`,
`HashMapPalette`, `GlobalPalette`); the `Palette` classes were listed, their bodies were not read. The scan shows
only that the write goes through `globalMap()` (the id map). The chunk save path uses `pack` /
`unpack` with a state codec (names and properties), not ids, which is why a lost mod block in a saved chunk loads
as air (B1-B9) and not as a crash.

**Vanilla client on an out-of-range block-state id.** Recorded in `registries-phase0.md` (the vanilla client
disconnects). Not re-measured here: the scan confirms the only senders (table above) all use ids of the stand-in.

**Chunk loading after an unknown key.** Measured earlier (B1-B9): the section loads with air for the unknown state,
one ERROR line per section, nothing is regenerated.

**`Bootstrap.validate` and missing translations.** `Bootstrap.validate()` calls `getMissingTranslations(Language)` and
passes each name to a lambda that only logs `Missing translations: {}` at ERROR (`Logger.error`). It does not throw.
`Commands.validate()` and `DefaultAttributes.validate()` are unrelated to mod entries. Conclusion: a registered mod
entry without a lang key costs one ERROR log line, not a boot failure. (`Bootstrap.checkBootstrapCalled` throws
`IllegalStateException` only if bootstrap has not run.)

**Unanswered login query.** `ServerLoginPacketListenerImpl.handleCustomQueryPacket(ServerboundCustomQueryAnswerPacket)`
calls `disconnect(Component)` for an answer it did not ask for. The vanilla client's answer to a query it does not know
(an empty answer) was not re-measured in this pass; the existing login-phase gate documents the observed behaviour. This matches the existing "Login-phase registry gate" design
(the gate lives in the configuration phase, not the login query).

**Where a server resource pack is pushed (for phase 1c).** `ServerResourcePackConfigurationTask.start` sends one
`ClientboundResourcePackPushPacket(id, url, hash, required, Optional<prompt>)` built from
`MinecraftServer$ServerResourcePackInfo` (`id()`, `url()`, `hash()`, `isRequired()`, `prompt()`). That is the single
seam for an owner-hosted pack URL: Arbor can supply a `ServerResourcePackInfo` (URL, SHA-1, id derived from the
hash) without a new pack protocol. The *data pack* side is `PackRepository`: it holds a `Set<RepositorySource>` passed
to its constructor, built in `ServerPacksSource.createPackRepository(LevelStorageAccess)`, called from
`net.minecraft.server.Main`. A mod data pack source therefore hooks `ServerPacksSource.createPackRepository` (add one
`RepositorySource`), not `PackRepository` itself, which has no add-source method and no public callers outside
`repository/`.

**Still to be measured (phase 1b tests, not blockers for writing code):** an extra `arbor/<mod>/` folder beside the
world (not scanned; the 1b removal test on a scratch world will show whether the game ignores it); and the `pack.mcmeta`
layout for a pushed pack (1c).

### Values in the player's own save (`ModContext.playerSave`, needs Arbor 0.9.0)

Why: `DataStore` writes reach the disk at once, a player's inventory only at the game's next player save. A mod that moves value
between the two (coins between a purse file and items) is wrong after a crash in between: duplicated after a deposit, lost after a
withdraw. A receipt stored in the player's own file is written by the same save as the inventory. Game access (26.3, javap):
`Entity.entityTags()`, `Entity.addTag(String)` (refuses past 1024 tags), `Entity.removeTag(String)`; `Entity.saveWithoutId` writes `Tags`
(`TAG_LIST_CODEC`) when the set is not empty and `load` clears and reads it; `PlayerList.playerIo` (private field) then
`PlayerDataStorage.save(Player)` for `flush()`. `ServerPlayer.restoreFrom` does not copy tags: a respawned player (and one back from the
End) has none, so a mod re-writes its value from its own file instead of treating "missing" as "revert". Removal: the tags stay as plain
tags in a game without Arbor. Not covered: the real server proof of the join order (tags readable in `onPlayerJoin`) is in the economy
mod's `scripts/run-economy-crash-test.sh`.

## Client events, world drawing and mouse polling (0.9.0)

`ClientEvents.onChatReceived`, `onScreenOpened`, `onScreenClosed`, `onDimensionChanged`, `onPlayerListJoin`,
`onPlayerListLeave` and `onWorldDraw`, plus `Client.isMouseDown`. The incoming-chat hooks sit on `ChatComponent`, not on
the packet handlers (those move to the client thread after their entry), and not on `addClientSystemMessage`, so a mod's
own `showMessage` never comes back as a received message. The packet-handler hooks are at `return`: the handlers throw
when called off the client thread, so a return only happens on it.

World drawing uses the game's own gizmo system (`net.minecraft.gizmos.Gizmos`): `WorldCanvas` calls `Gizmos.cuboid`,
`line` and `billboardText` (and `setAlwaysOnTop` for `seeThrough`) while the per-frame collection is open, so shapes are
depth-tested and drawn by the game with its own pipelines, no custom rendering. The budget is 512 shapes a frame per mod.
A server turns it off with the feature policy `worlddraw=off` (the listeners are then not called). Mouse polling reads
`MouseHandler.isLeftPressed/isRightPressed/isMiddlePressed`; the game tracks no other button, and there is no scroll
polling.
