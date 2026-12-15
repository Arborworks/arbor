# Spike: Arbor on Minecraft 26.4 (2026-12-14)

Status: spike, branch `spike/26.4`, local only. Question: what does it take to run Arbor on 26.4
(released 2026-12-08, protocol 778, world version 5136; 26.3 is protocol 777, world version 5023)?

All names below come from `javap` on the official jars (CLEANROOM.md applies; nothing copied). The tool is
`scripts/version-diff.py OLD_INNER_JAR NEW_INNER_JAR` (`--quick` for the hook table only).

## Headline

The server side is a small port: of 43 server hook applications, **41 are unchanged** and **2 moved**.
`TransformCheck` (the real transformer on the real 26.4 server classes, then the JDK verifier) passes all 43.
The client jar was fetched later (42 MB) and checked too: 1 more hook descriptor changed, and the client's
reflective API names are a larger job (below).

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

## Client (checked with the 26.4 client jar, no game launch)

`TransformCheck` client: 24 hooks apply and verify on 26.4 after one change (`Hud.extractRenderState` lost its
`DeltaTracker` parameter: `(GuiGraphicsExtractor)V`; graphics is still local 1). The check's reflection-name
step reports 5 of 80 client names missing, all in UI code:

| Reflective name | Now |
|---|---|
| `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)` | `extractRenderState(GuiGraphicsExtractor)V` (mouse and delta no longer passed) |
| `RenderPipelines.GUI_TEXTURED` | class moved to `net.minecraft.client.renderer.pipeline.RenderPipelines`; also new `gui.GuiPipeline` |
| `InventoryScreen.extractEntityInInventoryFollowsMouse(...)` | gone from the class (entity-in-inventory drawing changed) |
| `CycleButton$Builder.withValues`, `CycleButton$OnValueChange` | cycle buttons now share `AbstractCycleButton` (`$OnValueChange`, `$Builder`) |
| `DynamicTexture` (class named by the agent, flagged in the class list) | gone; `DynamicAtlasTree` exists, replacement not identified |

So the client work is the render/UI layer (`GameCanvas`, `LiveImages`, `UiImages`, `HudTextures`, `ClientScreens`,
`UiScreens`), not hooks. That code was not changed in this spike and no client was launched.

## Live server run

**Not run.** The real-server run (`scripts/run-test-server.sh`, now version-aware through `ARBOR_GAME_VERSION`) sat in the
shared `heavy-run.sh` queue for over an hour behind other sessions' runs and had not started when the spike's budget ended. What is proven
is offline: all 43 server hooks (and 24 client hooks) transform and pass the JDK verifier on the real 26.4 classes, and
the 26.4 agent builds. Not proven: that the server starts, that `hello-arbor` loads, that the dispatcher hook and the
registries hook fire at the right time, a bot join. Command for the next session (fresh dir, new port, with
`ARBOR_WAIT_SCALE=10` on a loaded box):
`ARBOR_GAME_VERSION=26.4 MC_SERVER_JAR=/root/scratch/arbor-dl-26.4/jar/server.jar ARBOR_SERVER_DIR=/root/scratch/arbor-server-26.4 ARBOR_PORT=<leased> /root/scratch/heavy-run.sh scripts/run-test-server.sh`
(without `ARBOR_JOIN_BOT=1`: the bot does not speak protocol 778).

## Effort estimate

| Area | Estimate | Notes |
|---|---|---|
| Server hooks | done (spike) | 2 moved hooks + 2 small agent adaptions (`EventBus`, `CommandRegistry`) |
| Server reflection surface at runtime | 0.5 to 1 day | the offline diff cannot prove every `Reflect.call` still has a matching signature; a full `run-test-server.sh` pass with the bot does |
| Test bot (`join_bot.py`) | 1 to 2 days | login flow changed, ~140 play ids shifted; best fix: read ids from `packets.json` per version |
| `check.sh` per-version | 0.5 day | fixture values keyed to 26.3 (run script now takes `ARBOR_GAME_VERSION`) |
| Client hooks | done (spike, 1 descriptor) | |
| Client UI/render reflection | 2 to 4 days | pipelines, textures, cycle buttons, inventory entity draw; needs a launched client to settle |
| Docs, CHANGELOG, dist scripts (`start-server.*`, `arbor-app.ps1` hard-code 26.3) | 0.5 day | |
| Total to "Arbor supports 26.4 server + client" | about 1 to 1.5 weeks of focused work | server alone about 2 to 3 days |

## Recommendation

One jar with per-version tables (what the code already does: `HookTables` keyed by `version.json`). The
hook table is the small part: 26.3 to 26.4 moved 2 of 43 server hooks and 1 more on the client. The bulk of the
version-specific code is reflective calls by name, and those are mostly stable on the server. A jar per
version would duplicate the agent, the bridge, the API and every example for a few table entries. Where a
call shape differs (like `Commands`' dispatcher), branch on the table or on `getMethod` presence, as this spike
does, and keep `scripts/version-diff.py` plus `TransformCheck` as the gate for each new version. Keep 26.3
until the CHANGELOG drops it (as `docs/versioning.md` says). Support the server first; the client's UI layer
is where the cost is.

## Risks

- **Saves**: 26.4 is world version 5136 (26.3: 5023). A 26.4 server upgrades a world in place and 26.3 cannot open
  it afterwards. Test only on fresh worlds (`run-test-server.sh` wipes its own folder); never point a 26.4
  server at a copy of a world that matters, and never at one that Arbor's registered-item or block stand-ins
  have written to without a backup.
- **Reflection mismatch is a runtime failure, not a startup one**: a changed signature surfaces when a mod
  first uses that feature. The `Reflect` helper matches by name and argument count, so a changed parameter
  type with the same count can fail late. The test bot must cover each feature on 26.4.
- **Online mode**: `MinecraftServer.getKeyPair` is gone and login encryption was reworked
  (`SessionKeyExchange`); anything Arbor does around login or encryption was not exercised.
- **Command permissions**: `CommandSourceStack` moved to a permission-set model in 26.4 (it also lost
  `dispatcher()`); mod command `requires(...)` predicates through Arbor's `Brigadier` helper need a run.
- A moved hook shows up as "HOOK MISSING" in the agent log at start, not a crash; mods then lose that event.

## Not done

- No client launch, no join of a 26.4 client; the 5 client reflection names are not fixed.
- The test bot is not ported (protocol 778).
- Reflect-name check by name only (see above).

## Reproduce

```
JAVA_HOME=<jdk 25> scripts/version-diff.py <26.3 inner jar> <26.4 inner jar> [--quick]
ARBOR_GAME_VERSION=26.4 MC_SERVER_INNER_JAR=<26.4 inner jar> ./gradlew :test:transformCheckServer --rerun-tasks
ARBOR_GAME_VERSION=26.4 MC_SERVER_JAR=<26.4 server.jar> ARBOR_SERVER_DIR=<new dir> ARBOR_PORT=<port> scripts/run-test-server.sh
```


## First real 26.4 server run (2026-12-14 09:43, queued run2)

Log: /root/scratch/arbor-dl-26.4/run2.txt (exit 1).

**Works:**
- The official 26.4 server started with the agent (Done in 0.7 s).
- hello-arbor loaded and ran:
  - server started, with mod data read back (`server start #1`)
  - named data
  - the repeating task (3 runs, then cancelled)
  - tick events every 600 ticks
  - world saved
- The chat, custom-payload and advancement hooks applied.

**Broken:**
- **Commands:** the console answered `arbor` with "Unknown or incomplete command". The moved `commands_created` hook (before `ExecutionCommandSource.resultConsumer` in `Commands.<init>`) did not leave Arbor's commands in the dispatcher.
  - Either the hook did not fire, or the commands were added to a dispatcher that is replaced or rebuilt later.
  - Next step: log in `CommandRegistry.install` whether it ran and which dispatcher it got.
- **Test script:** it waits for `arbor: 2 mod(s) loaded: data-hello, hello-arbor` and timed out. The excerpt above is only the tail of the log, so whether that line changed on 26.4 is still to be checked.
- Two candidates for the command failure:
  1. Local 2 in `Commands.<init>` is not the `CommandDispatcher` on 26.4, so `CommandRegistry.install` falls back to `getDispatcher()`, which 26.4 removed. The NoSuchMethodException would then be in the log above the excerpt.
  2. 26.4 builds or replaces the dispatcher after the constructor, for example per reload.

  Check this with `javap -c -p` on `Commands.<init>` (the local slots) and a log line in `install`, then run `ARBOR_GAME_VERSION=26.4` again.

  **Checked offline (javap, transformer):** candidate 1 is ruled out.
  - Local 2 is the new `CommandDispatcher`, and the hook fires after `Consumer.accept`, which registers the vanilla commands, and before `SuggestionBox`/`ParseBox.fromFullTree`. Mod commands added there are therefore in both trees.
  - The transformer passes `aload 2`, and the hook is applied: "hooked ... Commands.<init>(Consumer) -> commands_created".
  - That leaves timing. `CommandRegistry.install` returns at once when no mod has registered a command yet (`commands.isEmpty()`). If 26.4 builds `Commands` before Arbor loads the mods, which would be a change in server start order, the dispatcher gets nothing and nothing installs again later.
  - Fix to try: keep the last dispatcher seen and install into it when mods finish loading, or move mod loading earlier. Check with a log line in `install` (empty or not, which dispatcher).


## Root cause of the missing `arbor` command (run3, with a log line in `CommandRegistry.install`)

Run3 console.log (the test script prints only the tail; the full log is in the server dir's console.log):

```
[arbor] commands_created: com.mojang.brigadier.CommandDispatcher, 39 command(s) held
[arbor] could not register commands, game commands unchanged: java.lang.NoSuchFieldException: LEVEL_GAMEMASTERS
```

- The hook fired at the right time with the right object (the dispatcher), and the registry was NOT empty: mods load
  in `premain`, before the transformer is added, so the `commands.isEmpty()` / late-install theory above is wrong.
  No "remember the dispatcher and install later" change is needed.
- Actual cause: 26.4 removed the static fields `Commands.LEVEL_ALL/MODERATORS/GAMEMASTERS/ADMINS/OWNERS`.
  `CommandRegistry.Brigadier.permission()` and `GameAccess.permissionLevelOrThrow` read them by reflection, and
  `install` aborted (all-or-nothing) on the first command with a permission level.
- `Commands.hasPermission(PermissionCheck)` is unchanged. 26.3's static initializer builds the checks as
  `PermissionCheck$AlwaysPass.INSTANCE` and `new PermissionCheck$Require(Permissions.COMMANDS_MODERATOR/GAMEMASTER/ADMIN/OWNER)`;
  both classes and constants still exist in 26.4.
- Fix: `GameAccess.levelCheck(Class commands, int level)` reads the field when present (26.3, unchanged) and
  otherwise builds the check as above (26.4). Used by both call sites. `install` also logs which object it got and how many commands it holds.

### Further 26.4 command-tree differences found by the runs (run4-run6)

After the `LEVEL_*` fix the 26.4 server (building `SuggestionBox.fromFullTree` in the `Commands` constructor) rejects, in turn:
1. Brigadier `IntegerArgumentType`/`StringArgumentType` ("Invalid argument type: integer()"): use `net.minecraft.commands.arguments.IntegerArgument.integer()` / `StringArgument.word()/greedyString()` (same factory names). Fixed (`argType`).
2. Custom `requires` predicates ("Unsupported predicate ... use PermissionProviderCheck"): only `PermissionProviderCheck` is accepted. Permission-node commands now show to everyone in the tree and the node is enforced when the command runs. Fixed.
3. Custom `SuggestionProvider` ("Invalid suggestion type: arbor choices [wild, tame, sit]"). 26.4 accepts only `net.minecraft.commands.suggestions.CustomSuggestion.BrigadierWrapper`s (`CustomSuggestion.castOrThrow` throws otherwise). A wrapper holds a `CustomSuggestion` whose `serializable()` is a `SerializableCustomSuggestion` (registered types: `AskServer`, sounds, post effects, summonable entities, literal string...). `ServerOnlyCustomSuggestion` is the hook for mods: its default `serializable()` returns `AskServer.INSTANCE` (sent to clients as `ask_server`), and its abstract `generate(MinecraftServer, CommandContext<? extends SuggestionContext>, SuggestionsBuilder)` runs when the client asks. The context source is a `SuggestionContext` (a `ServerPlayerSuggestionContext` for a player), not a `CommandSourceStack`; `entity().createCommandSourceStack()` gives one. Arbor now builds a `java.lang.reflect.Proxy` of `ServerOnlyCustomSuggestion` (default methods through `InvocationHandler.invokeDefault`) delegating `generate` to the same Brigadier provider used on 26.3, and wraps it with the default `CustomSuggestion.toBrigadier()` (`CommandRegistry.Brigadier.askServer`). No new hook point is needed; 26.3 code paths are unchanged (`askServer` returns its argument when the tree is not serializable).
