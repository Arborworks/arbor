# Spike: Arbor on Minecraft 26.4 (2026-12-14)

Status: spike, branch `spike/26.4`, local only. Question: what does it take to run Arbor on 26.4
(released 2026-12-08, protocol 778, world version 5136; 26.3 is protocol 777, world version 5023)?

All names below come from `javap` on the official jars (CLEANROOM.md applies; nothing copied). The tool is
`scripts/version-diff.py OLD_INNER_JAR NEW_INNER_JAR` (`--quick` for the hook table only).

## Headline

The server side is a small port: of 43 server hook applications, **41 are unchanged** and **2 moved**.
`TransformCheck` (the real transformer on the real 26.4 server classes, then the JDK verifier) passes all 43.
The client side was not checked (no 26.4 client jar was downloaded, to save disk): see "Not done".

## Server hooks (what `version-diff.py` and `TransformCheck` found)

| Hook (event) | 26.3 | 26.4 | Status |
|---|---|---|---|
| 36 server hook points (`server_started`, `server_tick`, `player_joined`, `block_*`, `before_*`, `payload_*`, chat, death, explosion, piston, fire, menus, advancements, packs, saves, dialogs, ...) | present | same owner, name, descriptor | same |
| `registries_open` | `BuiltInRegistries.freeze()V` | gone; `BuiltInRegistries.bootStrap()` now delegates to a new class `BuiltinRegistryBuilder` (`bootStrap()` = `createContents()`, `freeze()`, `validate`) | moved: hook `BuiltinRegistryBuilder.freeze()V` (instance method, entry). The agent maps the subject class back to `BuiltInRegistries` (`EventBus`) |
| `commands_created` | `Commands.<init>(CommandSelection, CommandBuildContext)V`, `getDispatcher()` | one constructor `Commands.<init>(Consumer)V`; no dispatcher field and no `getDispatcher()` (the game keeps a `SuggestionBox` and a `ParseBox` built from the tree); `createVanilla(CommandSelection, CommandBuildContext)` and `registerVanillaCommands(...)` are static | signature changed: hook before the constructor's call to `ExecutionCommandSource.resultConsumer()` with the dispatcher (local 2) as subject; `CommandRegistry.install` accepts a dispatcher |
| `DedicatedServer.saveAllChunks(ZZZ)Z`, `PlayerList.remove/respawn`, `ServerGamePacketListenerImpl.broadcastChatMessage`, `LivingEntity.hurtServer/die`, `BlockItem.place`, ... | present | same | same |

Reflective names (`Reflect.call` and friends, 222 names): no server-side method name that Arbor calls
disappeared from the jar as a whole (the 26.3 names that are "not found in either" are client classes, which are
not in the server jar, and Arbor's own methods). That check is weak (a name that exists on any class passes),
so the real proof is the run below. Members the diff did show as changed in classes Arbor reaches by
reflection, to watch in a run: `CommandSourceStack` (lost `dispatcher()`, `registryAccess()`, `SharedSuggestionProvider`;
gained `holderLookups()`, `holderGetters()`; permissions are now `PermissionSetSupplier`), `LivingEntity`
(`applyItemBlocking` returns `Optional<Float>`, `checkFallDamage` lost a parameter), `ServerPlayer`
(`onInsideBlock` gained a `BooleanSupplier`), `ServerExplosion` (lost `getHitPlayers()`), `BlockItem.getPlaceSound`
(now takes `BlockSoundSet`), `MinecraftServer` (lost `getKeyPair()`; login encryption moved to
`SessionKeyExchange`), `PlayerList.removeAll()` became `removeAllForShutdown()`.

## Protocol (matters for the test bot, not for the agent)

`protocol_version` 777 to 778. From the data-generator `packets.json` of both jars: login changed
(`hello` and `login_compression` are gone; `key`, `setup_compression`, `apply_options`, and serverbound
`options_applied` are new), configuration gained clientbound `commands`, and in play a new clientbound packet
`add_entity_motion` at id 2 shifted **every** later clientbound play id by one (about 140 ids), plus
`clear_dialog`/`show_dialog`/`server_links`/`waypoint`/`custom_report_details`/`projectile_power` (moved in
a different way). Serverbound ids did not change. `scripts/join_bot.py` hard-codes both the protocol number and the
ids (now `ARBOR_BOT_PROTOCOL` for the number only), so a bot join on 26.4 needs a protocol-aware bot
(read ids from `packets.json` instead of constants) and the new login steps.

RESULTS_PLACEHOLDER
