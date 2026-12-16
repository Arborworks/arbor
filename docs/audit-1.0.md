# Arbor 1.0 hardening audit

Read-only audit of `Arborworks/arbor` at `origin/main` 7ba4cc5 (after #99 and #100) and the ten mod repos in the
org (economy, kdr, nations, mailboxes, homes, pets, conveyors, minimap, worldmap, dsh-link), done 2026-12-14.
Nothing here was run on a real server: every "proof" cited is a script that exists in a repo, and every UNTESTED
mark means "no script in any of the eleven repos exercises this", found by grep. Method and limits are at the end.

The only changes made with this audit are documentation additions (section 5). No API behaviour changed.

## Top findings, ranked (save integrity first)

| # | Risk | Finding | Where | Suggested fix |
|---|------|---------|-------|---------------|
| 1 | save | `FileDataStore` changes its in-memory map before it saves. If the save throws (disk full, permissions), the exception reaches the mod but memory keeps the new value and disk keeps the old one; the next successful save of any key then writes the change nobody committed. Economy's "debit first, refund if it fails" relies on a failed write meaning no change. | `agent/.../FileDataStore.java` `set`, `remove`, `setAll`, `removeAll` | Copy-on-write: build the new map, save it, then swap it in; on failure leave memory as it was. Not breaking. |
| 2 | save | `FileDataStore.save` writes a temp file and renames it, but never forces the temp file to disk. The Javadoc and docs promise "survives a crash"; that holds for a killed process, not for power loss, where some file systems can persist the rename before the data (empty or short file). | same | `FileChannel.force(true)` on the temp file before the move. Not breaking. |
| 3 | save | `arbor-data/` sits next to the server, not inside the world folder. Restoring a world backup, or copying a world to another server, does not roll the mods' data with it. Economy purses vs. coins in inventories, conveyor records vs. blocks, pet records vs. entities and nation claims vs. nothing all drift. No doc says "back up `arbor-data/` together with the world". | `DataStore` Javadoc, `docs/hooks.md` | Doc now (done, section 5). Longer term: `onWorldSaved` is the only common point; consider an optional `arbor-data` snapshot next to a world backup. |
| 4 | save | Registered blocks (EXPERIMENTAL): removing the mod turns every such block into air, permanently after the next save (docs/registries-phase0.md B4-B7), and a vanilla client that is sent one disconnects (B8). The API (`registerBlock`, `BlockSpec`, `BlockHandle`) is in the same `api` module that 1.0 freezes. | `Content.registerBlock` | Done in 0.8.0 (#115): `@Experimental` added and applied; see docs/versioning.md. Was: keep it out of the freeze: mark `registerBlock`/`BlockSpec`/`BlockHandle` `@Experimental` (or move to a separate artifact) and say in the 1.0 notes that it is not covered by semver. |
| 5 | save | Registered items: proven for inventories, containers, item entities and frames, but statistics, the recipe book and advancement data that name an item id are not rewritten, mob equipment and villager inventories were not run, and data packs that name the registered id still do (docs/hooks.md "Not covered (loud)"). Still behind `experimental=registries`. | `Content.registerItem` | Done in 0.8.0 (#115): `registerItem` and `registeredItemIds` are `@Experimental` (outside the freeze); the missing runs are still open. |
| 6 | save | Pets changes live vanilla entities (custom name, persistence, NoAI, Invulnerable) and records them only in `arbor-data`. Removing the mod without `/pets release-all` leaves mobs that never move, never despawn and cannot be hurt, and the world then has no way to say why. The pets test (`run-pets-test.sh` step 3) proves only that the plain game loads with no ERROR, not that the mobs are released. An entity in an unloaded chunk cannot be released at all (no entity load event, `docs/arbor-api-gaps.md` #1). | pets, `EntityHandle` setters | Add `Events.onEntityLoad` (additive); document in `EntityHandle` Javadoc that its setters write vanilla entity data the mod must undo; add an `onRemove`-style note to the capability list. |
| 7 | save | `Server.sidebar()` creates a real objective (`arbor_sidebar`) on the shared scoreboard and removes it only in the `server_stopping` hook. An autosave while it shows, or a crash, writes it into `scoreboard.dat`; no startup sweep was found for a stale one (the check at `GameSidebar.java:121` only reuses it when a sidebar is shown again). The test checks the graceful path only. | `GameSidebar`, `run-test-server.sh:663` | Remove a stale `arbor_sidebar`/`arbor_psb`-prefixed objective at `server_started`, and add a kill -9 step to the proof. Verify first; not run here. |
| 8 | save | Conveyors: records are saved with the world; after a crash between the game's save and the mod's, "recent belts revert to plain buttons" (its README). That is safe for the world and loses mod items. No script kills the server and checks the reconcile. | conveyors README, `run-conveyors-test.sh` | Add a kill -9 run; consider saving records on every change (they are small). |
| 9 | api | Interaction `hand()` is a `String` ("MAIN_HAND") on three events; pets and the other ports already filed it as a gap. A typo compares false forever. See API section A. | `BlockInteractEvent`, `EntityInteractEvent`, `ItemUseEvent` | Done in 0.8.0 (#115): additive `Hand handType()` on the three events; `hand()` is `@Deprecated(since = "0.8.0", forRemoval = true)`, removed in 1.0. |
| 10 | test | `Server.setBlockState`, `takeItem`, `insertItem`, `entitiesInBox` and the `EntityHandle` velocity/item calls mutate the world and are proven only by the Conveyors repo's own run, not by anything in Arbor CI. `ClientEvents.onScreenDraw` has no test anywhere. | section 4 | A small test mod in `test/` that places, reads back and removes a block and moves an item between two chests, plus a draw-callback step in a client run. |

Smaller points: no mod repo's CI run kills a server mid-write; the recipe data pack leaves a
`Missing data pack arbor/<mod>` line in the plain game's log after removal (accepted by the conveyors test, not
mentioned in Arbor's docs outside that script); `DataStore` has no versioned format for the `.properties` files
(a mod that changes its key layout has to carry its own migration).

## 1. API freeze review

`docs/api-schema.json` is generated from the compiled `api` module and checked in CI (`test/build.gradle.kts`
`apiSchemaCheck`); a quick re-check found no type or method in one and not the other. There is no `@Deprecated`
anywhere in `api/`, so the "deprecated for one release" rule in `docs/versioning.md` has nothing to lean on:
everything below can still be changed without a deprecation cycle until 1.0, and not after.

Legend: **B** = breaking for a mod built against 0.8.x, **A** = additive only.

### A. Strings that should be types

| Where | Today | Suggested | |
|-------|-------|-----------|--|
| `BlockInteractEvent.hand()`, `EntityInteractEvent.hand()`, `ItemUseEvent.hand()` | `String`, "MAIN_HAND" / "OFF_HAND" in prose | `enum Hand { MAIN, OFF }` (new top-level type) | B (or A if added as `handUsed()` and the String deprecated, which freezes two names for ever) |
| `FireSpreadEvent.kind()` | `"ignite"` / `"burn"` | `enum Kind { IGNITE, BURN }` | B |
| `Server.takeItem(.., String face, ..)`, `insertItem(.., String face, ..)` | `"up"`, `"down"`, `"north"`... | `enum Face` (shared with future block APIs) | B |
| `Text.color(String)` / `color()` | String (hex or name, undocumented here) | document the accepted forms; `BossBar.Color` is an enum for the same word | A (docs) |
| `ScreenBuildContext.Corner` vs `HudCanvas.Anchor` | two enums with the same four corners | one `Corner`; `Anchor` adds `CENTER` as its own type or a flag | B |
| `dimension` as `String` in `Location`, `ChunkPos`, `Box` callers and six events | namespaced id `minecraft:overworld` | keep String but say "namespaced id" in each Javadoc, or one `Dimension` value type | A (docs) / B |
| `EntityRef.typeId()`, `DamageEvent.damageType()`, `ContainerOpen.menuType()`, `FireSpreadEvent.blockId()` | game registry ids as Strings | fine (ids, not game types); say so once in `docs/versioning.md`: "ids are Minecraft's own and can change with the game" | A (docs) |
| `Server.blockState/setBlockState` | vanilla `BlockStateParser` text | that is the game's syntax in the contract; call it out in `docs/versioning.md` as the one place the frozen API depends on a game format | A (docs) |

### B. Naming

| Today | Problem | Suggested |
|-------|---------|-----------|
| Event payload types: `BlockEvent`, `CancellableBlockEvent`, `CancellableChat`, `ChatMessage`, `EntityInteract` + `EntityInteractEvent`, `ContainerOpen` + `ContainerOpenEvent`, `ItemUseEvent`, `PlayerMove`, `WorldSaved` | Three suffix styles; observe/cancel pairs share a stem (`EntityInteract` / `EntityInteractEvent`) so it is unclear which is which; `CancellableBlockEvent`'s Javadoc says "about to break" but it also serves `onBeforeBlockPlace` | One rule: `XEvent` for after, `BeforeXEvent` for cancellable (`BlockBreakEvent`, `BeforeBlockBreakEvent`...). B for all |
| `onBlockUse` (observe) vs `onBeforeBlockInteract` (cancel) | same click, two verbs | `onBlockInteract` + `onBeforeBlockInteract` (B, rename `onBlockUse`) |
| `Events.onEnterArea/onLeaveArea` vs `onPlayerMove` | fine, but they are `default` methods that hold state in the interface; a second implementation must copy that logic | keep; document that they are built on `onPlayerMove` (already is) |
| Boolean accessors: `Player.creative()`, `sneaking()`, `EntityHandle.onGround()` vs `ItemView.isEmpty()`, `Server.isLoaded`, `isContainer`, `Client.isKeyDown`, `Text.isUnderline` | two conventions in one API | pick `isX` for methods and plain names for record components; rename the three (B) |
| `Player.sendMessage(String)` + `sendMessage(Text)`, `CommandSender.reply(Text)` | fine; `broadcast(Text)` too | none |
| Exception text of unimplemented defaults: `"alias"`, `"register"`, `"literal"`, `"argument(Choice)"` | tell a mod author nothing | use the "X needs Arbor N or later" form of the neighbours (message only, A) |

### C. Optional vs null

Returns use `Optional` (`Server.player`, `blockAt`, `entity`, `ContainerOpen.pos`, `ItemView.arborId`,
`PlayerDeath.killer`). These return or accept `null` instead: `ModContext.resource(String)` (`byte[]`),
`ModInfo.requiresArbor`, `ModDependency.version`, `Player.sendTitle(.., subtitle)`, `DataStore.set(key, null)`,
`Text.color`. Suggested: `resource` returns `Optional<byte[]>` (B); the others are acceptable as "absent input", but
the Javadoc of each must say "null means any/none" (most do). `Optional` as a *record component*
(`ItemView`, `PlayerDeath`, `ContainerOpen`) is legal and consistent; keep it.

### D. Defaults that throw, return empty, or do nothing

The loader is the only implementer of these interfaces, so after 1.0 every `default ... throw new
UnsupportedOperationException("... needs Arbor 0.x or later")` is dead code unless a mod's *test double* hits it.
Three behaviours exist today for "not implemented":

* throws: most 0.6-0.8 additions (`Player.inventory`, `Server.blockState`...);
* silently empty: `Server.entity(UUID)` and `Server.spawn(..)` default to `Optional.empty()`, `ModContext.knownPlayers()`
  to an empty set, `ModContext.arborVersion()` to `"unknown"`;
* silently nothing: `Events.onBeforeEntityInteract` is `{}`, so a mod that registers a cancel handler on an old
  loader just never gets it (its Javadoc explains why; the schema marks it `default: true`).

Suggested for 1.0: say in `docs/versioning.md` that on an Arbor that passes `requires-arbor` none of these can fire,
and that test doubles should override what they use. Make `onBeforeEntityInteract` throw like its siblings, so the
three styles become two (B for the one mod that relied on the silent no-op, in practice none).

### E. Versioning markers

Only 20 `@since` tags exist; 0.8.0 additions have them, 0.6.0 and 0.7.0 ones say "needs Arbor 0.7.0 or later" in
prose. Add `@since` to every method and type from the CHANGELOG (A), so `docs/api-schema.json` can carry it.

### F. Things that are fine to freeze

`DataStore` (including `setAll`/`removeAll` atomicity wording), `Scheduler`, `Services` (one provider per type,
looked up by `Class`; note that a provider removed from the server makes a dependent fail at `lookup` unless it
declared the dependency), `ScreenSession.Status`, `BossBar.Color/Style`, `ArgType`, `Side`, and the `handle()`
escape hatches (documented as outside the policy in `docs/versioning.md`).

## 2. Removal-safety matrix

"Plain game" means the same world started with no agent and no mods. Proof = script that does that.

### Arbor capabilities

| Capability | Where state lives | World after Arbor or the mod is removed | Proof |
|------------|-------------------|-----------------------------------------|-------|
| `DataStore`, `serverData`, `playerData`, `data(name)` | `arbor-data/<mod>/*.properties` (side files) | Untouched; data waits for a reinstall. Not rolled back by a world restore (finding 3). | economy, nations, pets, conveyors `run-*-test.sh` restart steps; no kill -9 step anywhere |
| `Player.give/take/takeArbor/shrinkHeld/dropItem` | player inventory (vanilla stacks) | Ordinary vanilla stacks | economy step 3 |
| Virtual items `Content.item` | vanilla stack + `custom_data.arbor_id` (+ optional `item_model`) | Stand-in item with a stray component; a missing-model texture if `model` was set (docs/hooks.md "Models are optional") | economy, conveyors step 3/5 (`run-economy-test.sh:137`, `run-conveyors-test.sh:270`) |
| `Content.registerItem` (experimental) | world data as the stand-in item; real registry id only in memory | Stand-ins, nothing dropped | `scripts/run-test-registry.sh` runs 1-5; stats, recipe book, advancements, mob gear UNTESTED (finding 5) |
| `Content.registerBlock` (experimental) | chunk palette | Block becomes air, permanent after next save; vanilla client disconnects on joining a server that sends it | `run-test-registry.sh:165` (loss proven, not prevented) |
| `Content.recipe/shaped/shapeless` | data pack `arbor/<mod>` listed as enabled in the world's `level.dat`; files under `arbor-packs/<mod>` | One "Missing data pack" line in the plain game's log; recipes gone; recipe book entries ignored | `run-conveyors-test.sh:277` (allows exactly that line); not described in Arbor's docs |
| `Player.awardRecipes` | player recipe book (vanilla data) | Unknown ids dropped by vanilla | UNTESTED for removal |
| `Server.holograms()` | packets only (text displays are never added to the world) | Nothing to remove | `scripts/check-world-clean.py` in `run-test-server.sh:751,880` |
| `Player.showDialog` | packets only; sessions in memory | Nothing | `run-test-server.sh:894` (`arbor:dialog` absent from the world) |
| `Server.bossBar`, `Player.sidebar()` | packets only | Nothing | `run-test-server.sh:655-698` (packets); no world scan |
| `Server.sidebar()` (shared) | real objective on the world scoreboard, removed at stop | Graceful stop: clean. Crash or autosave while shown: stale `arbor_sidebar` objective in `scoreboard.dat` (finding 7) | graceful path only |
| `EntityHandle` setters (`setCustomName`, `setNoAi`, `setInvulnerable`, tags, persistence) and `Server.spawn` | vanilla entity data | Changes stay on the entity until the mod undoes them (finding 6) | pets step 3 (loads clean only) |
| `Server.setBlockState`, `takeItem`, `insertItem`, `EntityHandle.setVelocity/remove` | vanilla blocks, containers, item entities | Ordinary vanilla states and items | conveyors step 5; no Arbor-repo test |
| `Network` (mod channels), `setFeaturePolicy` | packets; policy in memory | Nothing | client runs; `clearFeaturePolicy` UNTESTED |
| Config (`config/<mod>.properties`, `arbor-permissions.properties`) | `config/` | Nothing in the world | n/a |
| Client UI (`openScreen`, HUD, keys, `liveImage`) | client only; per-mod `config/` file | Nothing in any world | `client-steps-*.sh` |
| Mod jar services (`Services.provide`) | memory | A dependent mod fails to load or look up; world unaffected | UNTESTED |

### Mod repos

| Mod | State | World after removal | Proof |
|-----|-------|---------------------|-------|
| economy | `arbor-data/economy/players/<uuid>.properties`; coins are virtual items | Coins stay as named gold nuggets; purses wait | `run-economy-test.sh` step 3 (plain game, same world) |
| kdr | `arbor-data/kdr/server.properties`; hologram is packets | Untouched | no removal run; hologram part covered by Arbor's world-clean scan; UNTESTED for the mod itself |
| nations | `arbor-data/nations/{nations,claims,power}.properties`; boss bar packets | Untouched, nothing added | `run-nations-test.sh` step 3 |
| mailboxes | `arbor-data/mailboxes/`; dialogs are packets | Untouched | no removal run; dialog packets scanned by Arbor; UNTESTED |
| homes | `arbor-data/homes/players/<uuid>.properties` | Untouched | UNTESTED (no plain-game step in `run-homes-test.sh`) |
| pets | `arbor-data/pets/` save plus **vanilla flags on live mobs** | Loads clean; mobs stay frozen/named unless `/pets release-all` ran | `run-pets-test.sh` step 3 (load only; release not asserted on the plain game) |
| conveyors | `arbor-data/conveyors/` records; blocks are vanilla buttons and crafters; recipe pack | Plain buttons and crafters, items keep stand-in; one "Missing data pack" line | `run-conveyors-test.sh` step 5 |
| minimap | client only, `config/arbor-minimap.properties` | Nothing | n/a (no server state) |
| worldmap | reads region files from a copy; the mod serves tiles from `worldmap-data/` | Writes nothing into the world | pytest roundtrip only; mod UNTESTED on a server |
| dsh-link | `arbor-data/dsh-link/` opt-out choices | Untouched | no removal run; UNTESTED |

## 3. Docs completeness

Method: compared every `api` type name with `docs/*.md` and `README.md`, and every game class and method name in
`agent/` reflection (class strings and `Reflect.call` names) with the same text.

**API types never named in any doc** (26): AdvancementEarned, BossBar, Box, CancellableBlockEvent,
CancellableChat, ChatMessage, ChunkPos, ClientWorld, CommandArgs, CommandHandler, DialogAnswer, EntityInteract,
EntityInteractEvent, ExplosionEvent, FireSpreadEvent, ItemUseEvent, KeyBinding, ModDependency, ModLogger,
PermissionProvider, PistonMoveEvent, PlayerMove, RecipeSpec, ServerStats, UiLimits, WorldSaved. Most have a
good Javadoc; the gap is that `docs/hooks.md` and the README never list them. Fixed with an index (section 5).

**Game classes used by reflection and absent from docs** (7): `ChatScreen`, `SystemToast`/`SystemToastId`/`ToastManager`
(client toasts), `MultiLineTextWidget`, `ImageWidget`, `Tooltip` (UI), `JsonParser` (food and consumable
components), plus 21 reflected method names with no mention in the "Game names" tables, among them
`Direction.byName`, `ServerChunkCache` send-to-trackers, `Container.getContainerSize`, `Level.isInWorldBounds`,
`ItemEntity.setItem/setPickUpDelay`, `Explosion.getDirectSourceEntity`, `LevelChunk.getMinY`,
`ServerPlayer.hasDisconnected`, `ItemStack.copyWithCount`. Added (section 5). The remaining unlisted names are
plain getters on classes the docs already list (for example `Objective` lookups, registry access) and are in
the Javadoc of the classes that use them.

**Other gaps**: the recipe pack's effect on `level.dat` and the "Missing data pack" line after removal;
`arbor-data` backup advice; `@since` coverage (section 1E); the player/server `handle()` escape hatch is
described in `docs/versioning.md` but not in the type docs of `EntityHandle`.

**Done in 0.8.0** (branch `docs/completeness-080`, checked against the code):

- `@since` is on every public `api` type (the first release that shipped it, found from the release tags) and on every
  default method that throws "needs Arbor X or later". Exceptions, owned by another change: `BlockInteractEvent`,
  `EntityInteractEvent`, `ItemUseEvent` (their `hand()` Javadoc) and `Content.registerBlock/registerItem`, `BlockSpec`,
  `BlockHandle` (the `@Experimental` change).
- Javadoc added to the accessors that had none and where the behaviour is stated by the type's own docs or code:
  `Cancellable`, `DataStore.get`, `CommandArgs`, `ModConfig.get*`, `ScreenSession.status/isOpen`, `Player.name/uuid/hasPermission(int)`,
  `Server.player`, `Network` text overloads, `EntityHandle` setters (the setters write vanilla data), `Text` styles and others.
- `DataStore` Javadoc, `docs/hooks.md` and the README now describe the real write path: forced to disk, copy-on-write on a
  failed save (top findings 1 and 2 are fixed in code on this branch: `FileDataStore.commit`, `FileChannel.force`).
- "Back up `arbor-data/` together with the world" is in the `DataStore` Javadoc, `docs/hooks.md`, the README Install
  section and `dist/README-INSTALL.md`.
- README server-event row lists the 0.8.0 capabilities (entity events, chunk surface, dynamic suggestions, dialogs,
  explosion/piston/fire events); the API types index names `ModelSpec`, `ModelPart` and the four virtual-block handler types
  (the only `api` types left unnamed in the docs).

Still open: the recipe pack's effect on `level.dat` and the "Missing data pack" line after removal; the `EntityHandle`
`handle()` escape hatch in the type docs; about 60 trivial accessors (record-style getters on event types, builder
setters on `ItemSpec`/`VirtualBlockSpec`/`BlockSpec`, `UiCanvas`/`HudCanvas` getters) still have no one-line Javadoc.

## 4. Test coverage gaps

Method: for each public method of the main interfaces, grep the Arbor test sources (`scripts/`, `test/`,
`example-*`, `mods/`, `examples/`, `tests/`) and the mod repos' `.sh`/`.py` and `src`. A hit in a file is not
proof; a miss is. "Conveyors only" means the mod's source uses it and its `run-conveyors-test.sh` drives it.

Ranked by risk (world mutation first):

1. **World-mutating, proven only in the Conveyors repo:** `Server.setBlockState`, `takeItem`, `insertItem`,
   `isContainer`, `isLoaded`, `blockState`, `entitiesInBox`; `EntityHandle.setVelocity`, `itemStack`,
   `extendItemLifetime`, `ageTicks`, `onGround`, `setCustomNameVisible`. Zero hits in the Arbor repo. A game
   update that renames one of these breaks silently for Arbor's own CI.
2. **Data safety under failure:** no script anywhere kills the server mid-run (kill -9) to check `DataStore`,
   the scoreboard objective (7), conveyor records (8) or pet flags.
3. **Cancellable events with a single test file:** `onBeforeItemUse`, `onBeforeChat`, `onBlockUse`,
   `onEntityInteract`, `onPlayerRespawn`, `onServerEmpty`, `onAdvancement`, `onPlayerMove` (one file each), no
   mod covers `onBeforeItemUse`, `onBeforeChat`, `onBeforeContainerOpen`, `onContainerOpen`, `onBeforeExplosion`,
   `onBeforeFireSpread`, `onBeforePistonMove`. These are the ones that decide whether a mod can protect a world.
4. **Never referenced by any test:** `ClientEvents.onScreenDraw` (0 files), `BossBar.hide/hideFromAll/showToAll`,
   `Network.clearFeaturePolicy`, `UiHandle.replaceRoot`, `UiState.setFlag/setIndex`, `Content.registeredItemIds`,
   `ClientWorld.topHeight`, `HudCanvas.anchorX/anchorY`, `Text.isUnderline`, `Text.suggestCommand` (mod use only),
   `Player.sneaking`.
5. **Removal runs missing for whole mods:** homes, kdr, mailboxes, dsh-link, worldmap (section 2). All of them
   store side files or packets only, so the risk is low; the cost of a plain-game step is a few lines each,
   copied from `run-economy-test.sh:137`.
6. **No contract test across repos:** nothing runs the ten mods against Arbor `main` on Arbor's CI, so an API
   change that breaks a mod is found when that mod's own check runs (`ARBOR_TEST_REQUIRES` exists for this).

## 5. What this branch changes

Only `docs/`: this file, and in `docs/hooks.md` a "Reflection names not listed above", a "Client game names not
listed above" and an "API types index" section, plus a `DataStore` backup note. `docs/api-schema.json` is
unchanged (no API change). No code, no scripts, no test changes.

## Method and limits

* Read the `api` module in full for the interfaces named above, `FileDataStore`, `GameSidebar` (partly),
  `docs/hooks.md`, `docs/registries-phase0.md`, `docs/versioning.md`, and each mod's README and `scripts/run-*-test.sh`
  removal steps. Test coverage is by grep, which over-counts (a mention is not an assertion).
* Findings 1, 2 and 7 are from reading the code and should be reproduced before fixing; 6 and 8 are from the mods'
  own READMEs and gaps files.
* The mod repos were cloned fresh from GitHub `main` on 2026-12-14; unmerged branches (for example pets AI in
  arbor#103) are not covered.
