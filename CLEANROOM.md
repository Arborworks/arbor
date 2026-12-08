# Clean room

Arbor is written without reading any other Minecraft modding project's code or docs.

## Allowed sources

- The official server and client jars (and the client's listed libraries, for class-hierarchy
  lookups only) for the target version, downloaded from Mojang's version manifest
  (`piston-meta.mojang.com`), checked against its published sha1. It is read with `javap` (class,
  method and descriptor names, bytecode of the hooked methods) and run unmodified on disk. It is
  never committed, copied into this repo, or redistributed, and neither is a modified copy.
- Mojang's own articles and data (e.g. the version manifest, and
  https://www.minecraft.net/article/removing-obfuscation-in-java-edition).
- The Java SE / JDK documentation: `java.lang.instrument`, `java.lang.classfile` (JEP 484),
  `java.util.ServiceLoader`.

## Not used

Fabric, Fabric Loader, Quilt, Forge, NeoForge, Mixin, SpongePowered, Paper, Spigot, Bukkit,
Sponge, their docs and wikis, community mapping projects, and any decompiled game source. No
third-party bytecode library either: the transformer uses the JDK's own class-file API.

## Honest limit

The code was written with an AI model (Claude) that has seen those projects during training.
Their general ideas (a Java agent, injecting calls at method entry and return, ServiceLoader-style
discovery, an event bus) are common knowledge, and the design here cannot be claimed to be
uninfluenced by them. What is claimed: nothing was copied or consulted while writing it, and
every game name used here was read from the 26.3 jar itself (see docs/hooks.md).

## Evidence log

| Date | What | Source |
|------|------|--------|
| 2026-12-07 | 26.3 server jar sha1 `33680f5f2ac32864d6d7cf5e56a705fdb3e05f4c`; version JSON has no `server_mappings` download; inner `server-26.3.jar` has 7,762 classes with full names (e.g. `net.minecraft.server.MinecraftServer`) and no short obfuscated class names | Mojang manifest + the jar |
| 2026-12-07 | Hook method names and descriptors; return sites; DedicatedServer overrides of `tickServer`/`stopServer` call `super` | `javap -p` / `javap -c` on the jar |
| 2026-12-07 | Test client `scripts/join_bot.py`: packet ids and protocol 777 from the game's own data-generator report (`--reports` -> `packets.json`) and the jar's `version.json`. The packet framing, compression and field layouts of handshake/hello came from the model's general knowledge of the protocol (no community protocol docs were opened), and worked on the first try against the real server | game data + model knowledge |
| 2026-12-07 | Real run on Temurin 25.0.5.1+2 (sha256-verified from Adoptium): all four hooks applied and fired | `scripts/run-test-server.sh` |
| 2026-12-07 | Bundler builds the game's `URLClassLoader` with parent = system loader's parent, so the bridge must be on the bootstrap class path | `javap -c net.minecraft.bundler.Main` |
| 2026-12-07 | Server slice 2 hook names (`useItemOn`, `destroyBlock`, `broadcastChatMessage`, `Commands.<init>`), Brigadier 1.3.11 method names (library bundled in the server jar), and the play-packet field layouts used by the test bot (chat, chat command, use item on, player action, player position, accept teleportation, player loaded): each from the class's `STREAM_CODEC` / `write` bytecode and `BlockPos` packing constants | `javap -c` on the jars |
| 2026-12-07 | 26.3's `ServerboundAcceptTeleportationPacket` carries id + x/y/z doubles + yRot/xRot floats (not just the id): found when the server rejected an id-only packet, then read from its codec | server log + `javap -c` |
| 2026-12-07 | Client jar sha1 `e877b6a07acd633fb3bb475002175cec036e7b87` (matches the 26.3 version JSON); client hook names; 55 client library jars downloaded and sha1-checked, used only so the verifier can resolve the class hierarchy (kept in /root/scratch, never in the repo) | Mojang manifest + `javap` |
| 2026-12-07 | Real server run: all 8 server hooks applied and fired (incl. block use/break, chat, /arbor, /hello, config file); client hooks proven offline (TransformCheck + DispatchSmokeTest) only | `scripts/run-test-server.sh`, `build.sh` |
| 2026-12-07 | Slice 3 command API: Brigadier 1.3.11 `then`/`requires`/`getArgument`/`StringArgumentType`/`IntegerArgumentType`; the game's `Commands.argument`, `Commands.hasPermission(PermissionCheck)` + `LEVEL_*` constants, `PermissionProviderCheck implements Predicate`, `CommandSourceStack.permissions()` (a `PermissionSet`, no int level in 26.3), `EntityArgument.player/getPlayer` | `javap -p` on the server jar and the bundled Brigadier jar |
| 2026-12-07 | Cancellable hooks: refusal paths of `ServerPlayerGameMode.destroyBlock` (`canDestroyBlock` false -> `iconst_0; ireturn`), `destroyAndAck` (false -> `ClientboundBlockUpdatePacket` with the real state), `tick()` (result popped), and `ServerGamePacketListenerImpl.broadcastChatMessage` (sole caller `lambda$handleChat$1`); injected code checked with javap on the transformed classes | `javap -c` on the jar |
| 2026-12-07 | Client HUD: 26.3's two-phase GUI (`Gui.extractRenderState` -> `Hud.extractRenderState(GuiGraphicsExtractor, DeltaTracker)` -> renderer), the early return on `LevelLoadingScreen`, the `isHidden` (F1) branches, `Hud.getFont()`, `Font.lineHeight`, `GuiGraphicsExtractor.text(Font, String, int, int, int, boolean)`, `guiWidth/guiHeight` | `javap -p` / `javap -c` on the client jar |
| 2026-12-07 | Test bot additions: `block_update` (8) and `player_chat` (66) clientbound ids from a regenerated `packets.json` (deleted afterwards); `ClientboundBlockUpdatePacket` = BlockPos long + state id varint | game data-generator report + `javap -c` |
| 2026-12-07 | Real server run, slice 3: `/hello Alex`, `/poke` refused for the non-operator bot and run from the console, player argument error ("No player was found") from the game itself, a cancelled break resynced to the client (block update with the real state), a cancelled chat not broadcast | `scripts/run-test-server.sh` |
| 2026-12-07 | Version detection: `version.json` (`"id": "26.3"`, protocol 777, resource pack 97.1, data pack 121.0) at the root of the bundler jar, the inner server jar and the client jar | the jars |
| 2026-12-07 | Slice 4 hooks: `PlayerList.remove(ServerPlayer)V`; `BlockItem.place(BlockPlaceContext)` and its `InteractionResult.FAIL` returns; a scan of every `net/minecraft/world/item/*` class showing no other `place(BlockPlaceContext)` (only `DoubleHighBlockItem` overrides `placeBlock`) | `javap -p` / `javap -c` on the server jar |
| 2026-12-07 | Slice 4 API names: `Entity.getUUID/getX/getY/getZ/getYRot/getXRot/level`, `Level.dimension`, `ResourceKey.identifier`, `ServerLevel.getServer`, `MinecraftServer.getAllLevels/getPlayerList`, `ServerPlayer.teleportTo(ServerLevel, double, double, double, Set<Relative>, float, float, boolean)`, `sendSystemMessage(Component, boolean)`, `createCommandSourceStack`, the `connection` field, `ServerCommonPacketListenerImpl.send(Packet)`, the three title packets' constructors, `PlayerList.getPlayers/getPlayer(UUID)/getPlayerByName/broadcastSystemMessage`, `BlockPos(int, int, int)`, `BuiltInRegistries.BLOCK`, `Registry.getKey`. Found on the real server: `ServerPlayer` is not a `PermissionSetSupplier`, so permission checks go through `createCommandSourceStack()` | `javap -p` on the server jar + server log |
| 2026-12-07 | SIGTERM behaviour: `net.minecraft.server.Main` registers a "Server Shutdown Thread" (`Main$1`) that calls `DedicatedServer.halt(true)` (sets `running` false, joins the server thread); `runServer` calls `stopServer` on its way out | `javap -c` on the server jar + a real run |
| 2026-12-07 | Test bot additions: `respawn` (84), `set_subtitle_text` (114), `set_title_text` (116) clientbound ids from the game's data-generator report (regenerated into a scratch folder, not kept) | game data-generator report |
| 2026-12-07 | `docs/design-registries.md` (design only): registry bootstrap/freeze, configuration-phase registry sync, chunk and item-stack codecs, pack formats; from javap on both jars and the data-generator `blocks.json` report, independently reviewed against javap | `javap -p` / `javap -c`, game reports |
| 2026-12-07 | Dedicated-server GUI window: the Swing `JFrame` is created with the title `Minecraft server` (`playtest` profile's `window.title_regex`); the server shows it unless started with `nogui` | `javap -c -p` on `net.minecraft.server.gui.MinecraftServerGui` |
| 2026-12-07 | Real client launch: JVM/game arguments, main class, natives-linux libraries, asset index id and the library `rules` from Mojang's own 26.3 version JSON; client files downloaded only from the URLs in it and in the asset index, sha1-checked (`scripts/fetch-client-files.py`) | version JSON + asset index |
| 2026-12-07 | `options.txt` keys (`onboardAccessibility`, `skipMultiplayerWarning`, `joinedFirstServer`, `tutorialStep`, `preferredGraphicsBackend`, ...) from the string constants in `net.minecraft.client.Options`; backend values `opengl`/`vulkan`/`default` from `javap -p` + strings of `net.minecraft.client.PreferredGraphicsApi` | the 26.3 client jar |
| 2026-12-07 | Network: `DiscardedPayload` codec lambdas, `ServerboundCustomPayloadPacket`/`ClientboundCustomPayloadPacket` (constructors, `payload()`, codec fallback sizes 32767 / 1048576), `handleCustomPayload` in `ServerCommonPacketListenerImpl`, `ServerGamePacketListenerImpl` (override) and `ClientCommonPacketListenerImpl`, `Identifier.parse`, `Minecraft.getConnection`, `BlockableEventLoop.execute`; netty `ByteBuf` methods from its public API | `javap -p` / `javap -c` on both jars |
| 2026-12-07 | Client API (keys, chat, screens), lane C: `Options.keyMappings`/`load()`/constructor shape, `KeyMapping` constructors + `consumeClick` + `Category.register/label`, `InputConstants.getKey(String)`/`Type`/`Key` and the `key.keyboard.*` names, `ClientLanguage.storage` (`Map.copyOf`), `Gui.hud/setScreen/screen`, `Hud.getChat/setOverlayMessage`, `ChatComponent.addClientSystemMessage`, `Screen` (abstract, protected ctor, `init()`, `addRenderableWidget`, `font/width/height`), `StringWidget`, `Button.builder/Builder.bounds/build/OnPress`, `Font.width/lineHeight`, `BlockableEventLoop.execute`, `Identifier.fromNamespaceAndPath/toLanguageKey` | `javap -p` / `javap -c` on the client jar |
| 2026-12-07 | Virtual items (phase 0 + 1a): `ItemStack` constructors/`set`/`getComponentsPatch`, `DataComponents` names, `DataComponentType.isTransient`/`$Builder`, `DataComponentPatch` stream codec layout, `CustomData`, `ItemLore`, `CompoundTag.putString`, `Inventory.placeItemBackInInventory`, `Prediction`, `Identifier.tryParse`, `Registry.containsKey/getValue`, the item-carrying packets' codecs (`ContainerSetSlot/SetPlayerInventory/ContainerSetContent`), the resource pack push/response packets and `ServerboundResourcePackPacket$Action`, `DedicatedServerProperties` resource-pack keys, `Bootstrap`/`CreativeModeTabs.validate`; client `ModelManager.getItemModel` (missing model fallback), the client jar's own `assets/minecraft/items/emerald.json` and `models/item/emerald.json` and a bundled data pack's `pack.mcmeta` for the file layouts | `javap -p` / `javap -c` on the server and client jars, `unzip -p` of game data |
| 2026-12-07 | Test bot item and resource pack decoding: item, data-component-type and pack packet ids from a regenerated data-generator report (`packets.json`, `registries.json`, scratch folder, not kept); the NBT network encoding and the component value layouts from the codecs above plus the model's general knowledge of NBT, verified by the bot decoding the real server's packets | game data-generator report + a real run |
