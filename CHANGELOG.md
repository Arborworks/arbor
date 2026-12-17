# Changelog

## Unreleased

## 0.9.0 (2026-12-17)

Arbor 0.9.0 is about not losing data and about keeping a pack of mods in step. Highlights:

- **Crash-safe player saves.** `ModContext.playerSave(Player)` keeps a mod's small values in the player's own save, so they are written with the player, not in a separate file that a crash can leave out of step.
- **Picture maps.** `Server.mapImages()` draws an image onto a map item.
- **A mod recipe with an unknown ingredient no longer stops the server.** Arbor 0.8.0 is affected: one mistyped ingredient in a mod's recipe file stopped a 0.8.0 server from starting. Upgrade to 0.9.0 if a mod of yours adds recipes.
- **Mod-set sync.** A server can list the jars its players should run; clients see the difference and can match it with one click, with hash checks, backup and rollback.
- **Shared and personal config settings, a support report with a redactor, a tree theme for the main menu, more client events, chat formatting, mounting and breeding events, and a desktop app that backs up before it changes anything.**

Known issue: a server that has not set up mod-set sync (no `client-mods/` folder) still sends an empty set, so a client that runs mods sees "Your mods differ from the server's" and the Match button, with its own mods listed as extra. Nothing is blocked under the default policy (`warn`); a server owner can set `policy=allow` in `config/arbor-modsync.properties` to silence it. This will be fixed in a later release.

Everything below is the full list for this release.

- **Mod-set sync, part 1: fingerprint, handshake and server policy.** A server lists the jars a client should run in
  `client-mods/`; each joining Arbor client is sent the set (id, version, sha256 per jar, and a 12-hex fingerprint) on
  the new `arbor/modset` channel (after the unchanged `arbor/hello`; older peers ignore it) and answers with its own.
  The server logs the diff (missing / different / extra), and `config/arbor-modsync.properties` sets the policy:
  `allow`, `warn` (default) or `require` (a client missing or differing from the set is removed after a grace period
  with a readable message). `/arbor fingerprint` prints the code. Format and test vectors: docs/mod-set-sync.md.
  Proof: `ModSetTest` (`./gradlew :test:modSetTest`) and `scripts/client-steps-modsync.sh` on a real client.
- **Mod-set sync, part 2: the server's download endpoint.** `http-port` in `config/arbor-modsync.properties` starts a
  small HTTP server (JDK `HttpServer`) that serves `GET /modset.txt` and `GET /mods/<sha256>.jar` for exactly the jars in
  `client-mods/` (a request can only name a hash in the current set; 60 requests a minute per address), and the `arbor/modset`
  message carries it (`http :<port>`, or `http-public`). `url.<id>=<https url>` adds a per-mod mirror. Spec: docs/mod-set-sync.md section 5.
- **Mod-set sync, part 3: staging, apply at launch, backup and rollback.** `ModStage` downloads the jars a client lacks
  or has in another build into `mods-staged/<fingerprint>/` (each jar's sha256 and size checked before it is kept; a
  per-mod mirror first, then the server's endpoint) and writes `plan.json` (`arbor-plan/1`, the layout the Arborworks pack
  tool uses) and the pending slot. In the agent's premain, before any mod loads, `ModApply` re-hashes the stage, copies
  `mods/` to `mods-backup/<time>/` (newest five kept), moves replaced and extra jars to `mods-disabled/<time>/` (nothing
  is deleted), copies the new jars in and checks them; any failure restores the backup. The new set is on probation until
  the client has started; a launch that finds it unconfirmed rolls it back (the new jars stay in `mods-disabled/`).
  Proof: `ModApplyTest` and `scripts/run-test-apply.sh confirm|abandon` on the real client.
- **Mod-set sync, part 4: the diff screen and the one-click fix.** When a server's client set differs, the client prints one
  chat line; the Mods screen shows the fingerprint, the status (same mods, or what differs) and a "Match the server's mods..."
  button. That screen lists missing / different (other version, or same version and another file) / extra in plain words,
  says mods are code, offers "also move my extra mods aside", and downloads (progress shown) into `mods-staged/`; the jars
  are applied at the next launch. The Mods screen also reports an apply or a rollback. The set is kept after leaving a server,
  so a player removed under `require` can fix it from the title screen. Proof: `scripts/test-modsync-fix.sh` (a real client
  joins a server with a different set, accepts the fix, relaunches and matches) with screenshots in docs/mod-set-sync.md.
- **Mod-set sync, part 5: the set from an Arborworks/pack file or feed.** `pack-file=` (an `arbor-pack.json` and its
  `arbor-pack.lock.json`) or `pack-feed=` (a published `latest.json` URL) in `config/arbor-modsync.properties` replace the
  `client-mods/` folder as the server's client set. Jars are verified against the lock (presence, size, sha256, descriptor id and
  version) and the set against the lock's or feed's fingerprint; a mismatch refuses the whole pack and says why. Per-mod urls become mirrors; a feed's
  jars are downloaded from the feed's own addresses. `scripts/test-modsync-fix.sh pack|feed|title` proves each on the real client
  (including the fix from the title screen after `require` removed the player).

- **Shared and personal config settings.** `ModConfig.declare(key, ConfigScope.SHARED[, needsRestart])`: while joined to an
  Arbor server that runs the same mod, the server's value for a shared key is what the mod reads (in memory only, never
  written to the player's file) and `onConfigChanged` fires on join and on leave; needs-restart keys are only listed.
  The generated config screen shows a "set by server" badge, the Mods screen lists the server's settings. New channel
  `arbor/settings`. Default methods throw "needs Arbor 0.9.0 or later". Proof: `scripts/run-test-shared-settings.sh`.
  `/arbor settings` (list), `/arbor settings resend` and `/arbor settings reload` (re-read the config files, push live).
  See docs/config-scopes.md.
- **Support report with a redactor.** `/arbor report` (operators and the server console) and a **Save a report** button on
  the Mods screen write `arbor-reports/arbor-report-<time>.zip` in the game folder: the game log (last 2 MB), the newest 3
  crash reports, the mod list with versions, jar hashes and a short mod-set code, the mods' config files, and a
  `manifest.txt` saying what is inside and what was left out. Every text passes a redactor that removes the operating
  system user name (paths and on its own), player names (`<player-1>`), IP addresses (`<lan-ip>`, `<ip>`, `<ipv6>`;
  loopback and version numbers stay), tokens and passwords, e-mail addresses and UUIDs, and collapses repeated log lines.
  Files are named one by one from an allow-list; worlds, saves, backups and `arbor-data` are never read. Tests:
  `RedactorChecks` (fixtures) plus real server and client runs.
- **Tree theme for the main menu.** On the 26.3 client the title screen gets a built-in forest look: a tree
  panorama, an "ARBOR" wordmark in place of "Java Edition" (the Minecraft logo is untouched), tree splash texts,
  wood and leaf buttons, falling leaves and an "Arbor <version> · N mods" line. It is a built-in resource pack the
  agent adds to the client's pack repository (hook `pack_repository_built`, no `options.txt` change) plus two
  title-screen draw hooks. On by default; the Mods screen has a "Tree theme: On/Off" button (applies at once,
  `theme=false` in `config/arbor.properties`) that restores the vanilla look completely. See docs/theme.md.
  `scripts/run-test-client.sh` gets `ARBOR_TITLE_ONLY=1` (no server, title-screen screenshot) and `ARBOR_THEME=off`.
- **More client events, world drawing and mouse polling.** `ClientEvents.onChatReceived`, `onScreenOpened`,
  `onScreenClosed`, `onDimensionChanged`, `onPlayerListJoin`, `onPlayerListLeave` (new hooks on the chat component, `Gui.setScreen`,
  the respawn and player-info handlers). `ClientEvents.onWorldDraw(WorldCanvas)`: block and box outlines, filled boxes,
  lines and camera-facing labels in the 3D world, drawn through the game's gizmos (depth-tested, optional see-through),
  immediate-mode, 512 shapes a frame per mod (a canvas kept past its callback draws nothing), off when a server sets the feature policy `worlddraw=off`.
  `Client.isMouseDown(button)` (left, right, middle). Default methods throw "needs Arbor 0.9.0 or later". Proof: transform
  checks of the new hooks and reflected members against the 26.3 client jar, `WorldShapesChecks`; no in-game run yet.
  See docs/hooks.md.
- **Chat formatting, mounting and breeding events (A10, A11).** `Events.onChatFormat` (replace how a message is shown, e.g. a
  nation tag or colour; the signed message and its signature are kept, only the unsigned content changes, so vanilla clients
  are not kicked and see the "modified" marker), `onBeforeMount` (cancellable; ordinary `startRiding`, not `/ride` or chunk
  loading), `onBeforeEntityBreed` (cancellable; both parents have `resetLove()` called, no baby, no xp) and `onEntityBreed`
  (parents and child, observe only). Default methods throw "needs Arbor 0.9.0 or later". See docs/hooks.md.
- **A fresh-machine test for the desktop app.** `arbor-app.ps1 -FreshMachineTest` plays a stranger's first run in a
  throwaway sandbox (paths with spaces and brackets; states: clean, 40 other launcher installations, 300+ files in the
  mods folder, a launcher that was never opened), prints PASS/FAIL lines, and exits 5 on any failure. The real launcher,
  folders and desktop are never touched and nothing is launched. `Install-Arbor` and `Uninstall-Arbor` were split out of
  the main block to make this possible (no behaviour change). Tests: `dist/test_arbor_app.py`.
- **The Arbor desktop app backs up before it changes anything, and can undo.** Every change to the launcher's installation
  list, to an Arbor file the install replaces, or (copy only) to the client mods goes first into
  `%LOCALAPPDATA%\Arbor\backups\<timestamp>\` (newest 5 sets kept). A write that fails or does not read back is rolled
  back automatically. `install-record.json` lists the files (with sha256) and shortcuts the app wrote, and `-Uninstall`
  removes only those. New `-RestoreBackup` puts the newest backed-up installation list back. Nothing but old backup sets is
  ever deleted. Tests: `dist/test_arbor_app.py`.
- **The Arbor desktop app gets a window and a tree icon.** Clicking Arbor on Windows opens an Arbor window (banner, Arbor
  and Minecraft versions, the client mods in `client-game\mods`, Play / Open mods folder / Close; Enter plays, Esc closes)
  before the Minecraft Launcher opens. `-NoSplash` keeps the old straight-to-launcher behaviour; a window that cannot be
  built is skipped with one log line. The launcher installation and the shortcuts use the new Arbor tree icon. New pixel
  art (CC0, `ART-LICENSE.txt`) and a `VERSION.txt` ship in the dist zip. Tests: `dist/test_arbor_app.py`.
- **"This world last ran with a different mod set" warning.** Arbor records, per world, the mod jars (file name and
  sha256) the world was last opened with, in `arbor-data/world-mod-sets/<world>.json` (never inside the world folder).
  When a dedicated server starts (world = `level-name`) or a single-player world is joined, a changed set is reported:
  the server log gets a `WARNING:` line and every operator who joins gets it in chat; a single-player player gets a chat
  line and a toast. The first run only records. The older record is kept as `<world>.previous.json`. Nothing is
  changed or deleted. Tests: `WorldModSetChecks` (offline) plus a real server run.

- **Values in the player's own save (`ModContext.playerSave(Player)` -> `PlayerSave`).** Small key/value data stored as scoreboard
  tags `arbor:<mod id>:<key>:<value>`, which the game writes into the player file (`Tags`) in the same save as the inventory, so a
  receipt set in the same tick as an item change is saved together with it or not at all (a `DataStore` write reaches the disk at
  once, the inventory only at the game's next player save: a crash between duplicates or loses items). `PlayerSave.supported()`,
  `get`, `set`, `remove`, `keys`, and `flush()` (best effort: the game's own `PlayerDataStorage.save` for this player). Limits: key 1-32
  of `a-z0-9_-`, value 0-200 of `A-Za-z0-9_.,+-`, 16 keys per mod and player. Removal-safe: a game without Arbor loads the tags as
  ordinary tags (`/tag @s list`). Not copied by the game to a respawned player (`ServerPlayer.restoreFrom`): a mod must treat a missing value as
  "lost", not as "never set". Default method returns `PlayerSave.UNSUPPORTED` (reads empty, writes throw). No new hook points.
  Proof: `PlayerSaveTagsTest`, `ModRobustnessTest`; javap of 26.3 (`Entity.entityTags/addTag/removeTag`, "Tags" saved and loaded);
  the real-server crash run is in the economy mod's `scripts/run-economy-crash-test.sh`.
- **Fixed: a mod recipe with an unknown ingredient stopped the whole server (0.8.0 is affected).** In 26.3 recipes load as a registry, so
  one `minecraft:whaet` made the game fail with "Failed to load datapacks, can't proceed with server load". `RecipePacks` now leaves out (and logs the
  mod, the recipe and the id) a recipe with an unknown ingredient item, `minecraft:air`, an unknown stand-in or use-remainder item, or an unknown consume
  effect; all other recipes load. Tags are not checked (not known yet); an unknown tag may still stop the load (docs/hooks.md). If the registry cannot be
  read, nothing is dropped. Proof: unit checks in `ModRobustnessTest.recipes`; `tests/data-mods/bad-recipe` + `scripts/run-test-server.sh` written, NOT yet run on a real server.
- **Map images (0.9.0).** `Server.mapImages()` -> `MapImages.create(int[] argb)` allocates a new map id from the game's own counter and draws a
  128 x 128 picture on a locked map that vanilla clients show in hand and in item frames; `MapImage.setPixels` redraws it for every copy
  (cartography-table copies share the id), `MapImage.give(Player, name, lore)` hands out a named filled map, `MapImages.get(id)` answers only
  for maps this mod made (a mark in the saved map's centre that no ordinary map has; a player's map is never returned or changed). The game saves the
  pixels in `data/minecraft/maps/<id>.dat`, so the picture and a normal map stay in the world when the mod is removed (design A, `docs/design-map-images.md`).
  ARGB -> map palette conversion is pure code (`MapPalette`, unit-tested with the 26.3 colour table). Limits: 256 new pictures per mod per run, exact
  128 x 128 size, name and lore lengths. Server-thread only, enforced. Default method throws "needs Arbor 0.9.0 or later". No new hook points (no
  TransformCheck rows). Proof so far: unit checks in `ReachChecks.mapImageChecks` (run); `/arbormap`, `/arbormapagain`, `/arbormapbad` and their assertions in
  `scripts/run-test-server.sh` are written but NOT yet run on a real server. See docs/hooks.md, "Map images".
- **Test bot: a survival dig works.** `join_bot.py`'s `break <dx> <dy> <dz> <seconds>` and `stopbreak` cues ended the dig with player
  action 2 (abort in 26.3) instead of 3 (stop), so the block stayed. Instant breaks were not affected. Pinned in `scripts/test_join_bot.py`.

## 0.8.0 (2026-12-15)

- **Fixed: a data file that cannot be read is no longer treated as an empty store.** Bad UTF-8, a malformed escape or a lock makes every
  read throw again, and a write never replaces the file, so a mod's old balance, home or pet record stays on disk instead of being
  overwritten by the next save (`FileDataStore`).
- **Fixed: `Content.give` of a virtual item with a large count** hands out stacks of at most 64 (what does not fit drops as ordinary
  stacks; the game cannot save a stack above 99). More than 100,000 in one give is refused. A partly delivered give is never reported as failed.
- **Tab completion on 26.4.** `choose(...)` lists and `suggests(SuggestionProvider)` complete on 26.4 again: the providers are wrapped in the game's own
  `ServerOnlyCustomSuggestion` (sent to clients as `ask_server`), which 26.4's serializable command tree accepts. No new hook points; 26.3 is
  unchanged. See docs/spike-26.4.md.
- **API freeze markers (audit 1.0 findings 4, 5, 9).** New `@Experimental` annotation (runtime retention): not covered by semantic
  versioning, outside the 1.0 freeze. Applied to `Content.registerItem`, `registeredItemIds`, `registerBlock`, `registeredBlockIds`,
  `BlockSpec` and `BlockHandle`; `docs/api-schema.json` records `"experimental": true`. `BlockInteractEvent`, `EntityInteractEvent` and
  `ItemUseEvent` get `Hand handType()` (replaces the unreleased `handSide()`; the default maps `hand()`, unknown text and null are
  `MAIN_HAND`, never throws); `String hand()` is deprecated for removal in 1.0. No new hook points. Proof: unit checks in
  `DispatchSmokeTest`. See docs/versioning.md.
- **Chunk surface (bulk chunk read).** `Server.chunkSurface(dimension, chunkX, chunkZ, ChunkSurface.Kind)` -> `Optional<ChunkSurface>`: the top y,
  top block id and vanilla map colour id of all 256 columns of a loaded chunk in one call (`WORLD_SURFACE` or `MOTION_BLOCKING` heightmap), as a
  copy. Empty for an unloaded chunk or unknown dimension; never loads or generates a chunk. Default method throws "needs Arbor 0.8.0 or later".
  No new hook points. Proof: `scripts/run-test-server.sh` (`/arborchunk` compares every column with `blockState` and logs the timing). See
  docs/hooks.md, "Chunk surface". Built for the worldmap mod's live tiles.
- **Effects (sounds and particles for vanilla clients).** `Server.effects()` -> `Effects.playSound(Location, soundId, Channel, volume, pitch)`
  (everyone in the dimension within the game's range; returns how many were sent it), `playSound(Player, ...)` (one player
  only), `spawnParticles(Location, particleId, count, spreadX, spreadY, spreadZ, speed)` and `spawnParticles(Player, Location, ...)`.
  Single packets: nothing is added to the world. A sound id that is not registered is sent as a custom id, which the client plays
  if a resource pack defines it; particles that need options (dust, block...) are refused. Bad ids, locations, dimensions,
  volume (0 to 100), pitch (0.5 to 2), count (1 to 500), spread (0 to 32) and speed (0 to 10) throw IllegalArgumentException.
  Default method throws "needs Arbor 0.8.0 or later". No new hook points. Proof: `/arborfx`, `/arborfxprivate`, `/arborfxbad`
  in example-mod, `scripts/run-test-server.sh` (the bots decode the packets). See docs/hooks.md, "Effects".
- **Dynamic tab completion.** `CommandBuilder.suggests(SuggestionProvider)` after `argument(...)` / `optionalArgument(...)`: the
  callback gets the sender and the partial word and returns candidates (known offline players, a mod's own names). Works for
  unmodified vanilla clients (the command tree says `ask_server`). Results are filtered by the typed prefix, de-duplicated and
  capped at 100; an exception is logged once and gives no suggestions; a slow callback is logged (it runs on the server thread).
  New `Server.knownPlayerNames()` (the user cache's names, online or not). New `SuggestionProvider`. Default methods throw
  "needs Arbor 0.8.0 or later". No new hook points. Proof: unit checks plus `scripts/run-test-server.sh` (the join bot asks for
  completions of `/suggestdemo` and `/suggestboom`). See docs/hooks.md, "Subcommands, aliases and choices".
- **Test harness:** the client test takes the first free display, a dropped bot says why, a stalled host is reported as such, the first
  bot stays for every step that names it, and the pets AI step waits for the wolf's chunk. No change to Arbor itself.
- **Fixed: a crash no longer leaves Arbor's sidebar in the world.** A server killed while a mod showed a sidebar kept the
  `arbor_sidebar` objective in `scoreboard.dat`; the next start removes it before any mod runs (one log line), and the plain
  game no longer lists it. Proved by `scripts/run-test-sidebar-crash.sh` (SIGKILL, restart, clean stop), part of `check.sh`.

- **Display models (multi-part models for vanilla clients).** `Server.models()` -> `Models.create(Location, ModelSpec)` -> `Model`
  (`moveTo`, `rotate(yaw)`, `interpolation(ticks)`, `setPart`, `removePart`, `part`, `partNames`, `remove`; `Models.list()`).
  A `ModelSpec` is named `ModelPart`s: a block state, a vanilla item or an Arbor virtual item, each with an offset, scale and
  rotation. Packet-only block and item display entities: nothing is added to the level or saved. With `interpolation` above 0
  the client glides between states, so a windmill's blades turn smoothly from one `setPart` per step. Shown within 64 blocks and
  sent again on join, respawn, dimension change and coming into range; removed when the server stops or the mod fails to load;
  16 models per mod, 32 parts per model; bad numbers, names, blocks and items are refused. Default methods throw "needs Arbor 0.8.0
  or later". No new hook points. Proof: `/arbormodel` in example-mod, `scripts/run-test-server.sh` (the bot sees the parts, the
  animation data, teleports) and `scripts/check-world-clean.py` (no display entity in the saved world), a real-client screenshot. See docs/hooks.md, "Display models".
- **Pets AI pack (entity events, per-entity data, pathfinding, owner and sitting).** `Events.onEntityLoad` /
  `onEntityUnload` / `onEntityRemove` (`EntityHandle`; not for players; hook rows in `ServerLevel$EntityCallbacks`);
  `ModContext.entityData(uuid)` / `knownEntities()`: per-entity data in the mod's own side file
  (`arbor-data/<mod>/entities/<uuid>.properties`), **never in the entity's saved data**, deleted when the entity is removed for
  good; `EntityHandle.moveTo(Location, speed)` / `stopMoving()` / `moving()` (the mob's own navigation); `tameable()`,
  `ownerId()`, `setOwner(uuid)`, `sitting()`, `setSitting(boolean)` for wolves, cats and parrots (these write the game's own
  saved owner and sitting fields: vanilla data that works without Arbor); `Hand` and `handType()` on the interaction events.
  Default methods throw "needs Arbor 0.8.0 or later". Proof: `scripts/run-pets-ai-test.sh` (in `check.sh`): events,
  record cleanup, a walking pig, the wolf's own NBT, no Arbor key in the saved world, the plain game loads it with no
  warning. See docs/hooks.md, "Pets AI pack".
- **Holograms (floating text for vanilla clients).** `Server.holograms()` -> `Holograms.create(Location, Text)` -> `Hologram`
  (`setText`, `moveTo`, `billboard`, `background`, `scale`, `shadow`, `remove`; `Holograms.list()`). Packet-only text display
  entities: nothing is added to the level or saved, so a world loads the same without Arbor. Shown to players of the dimension
  within 48 blocks and sent again on join, respawn, dimension change and coming into range; removed when the server stops or the
  mod fails to load; 64 per mod; bad numbers, text and words are refused. Default methods throw "needs Arbor 0.8.0 or later".
  No new hook points. Proof: `scripts/run-test-server.sh` plus `scripts/check-world-clean.py` (no `text_display` in the saved
  world; the plain game loads it with no warning). See docs/hooks.md, "Holograms".
- **Dialog forms for vanilla clients.** `Player.showDialog(DialogSpec, Consumer<DialogAnswer>)` shows a form (title, text lines, text,
  toggle, number and option inputs, buttons) through the game's own dialog screen on an **unmodified** client and calls back once
  with the values and the pressed button. New `DialogSpec` (builder), `DialogAnswer`, `DialogHandle`. Answers are checked: a
  random per-dialog token, issued to one player, valid once for 10 minutes, values validated against the spec, 8 open dialogs per
  player. Nothing is saved to the world. New hook point `custom_click`. Default method throws "needs Arbor 0.8.0 or later" on an
  older Arbor. See docs/dialogs.md and docs/hooks.md. Proof: `scripts/run-test-server.sh` (join bot answers a dialog, replays and
  forges answers) and `scripts/client-steps-dialog.sh` (real client).
- **Virtual blocks (design A0, phase 1b).** `Content.virtualBlock(id, VirtualBlockSpec)` returns a `VirtualBlock`: an ordinary vanilla
  stand-in block plus an identity record Arbor keeps in `arbor-data/<mod>/blocks/` (atomic per-region JSON), never in the world. The mod gets
  `onPlace` (pick the final state or refuse), `onUse`, `onBreak` and `onStale`; breaking drops the mod's virtual item instead of the stand-in's
  vanilla drop; a record whose block was changed by anything else (piston, explosion, `/setblock`, another mod) is dropped, never applied.
  Also `place`, `adopt`, `remove`, `isAt`, `recordAt`, `Content.virtualBlockAt` and `virtualBlockRecords`. Names are kept apart from the
  experimental registered `BlockSpec`/`BlockHandle`. Default methods throw "needs Arbor 0.8.0 or later". No new game names (docs/hooks.md,
  "Virtual blocks"). Proof: `scripts/run-test-vblocks.sh` (kill -9, world copies, mod removal on scratch worlds) and `VirtualBlocksTest`.
  Virtual blocks are blast-proof and immovable (`before_explosion` / `before_piston_move`), so they cannot be laundered into their stand-in. Showcases: the `conveyors` and `economy` mods.
- **Conveyor API (virtual blocks, item entities, containers):** new default methods, each throwing "needs Arbor 0.8.0 or later" on an older Arbor.
  `Server.isLoaded(Location)`, `blockState(Location)` / `setBlockState(Location, String, boolean onlyIfReplaceable)` (vanilla state strings,
  never loads a chunk), `entitiesInBox(dimension, ...)`, `isContainer`, `takeItem(container, face, count, dropAt)` and `insertItem(entity,
  container, face, max)` (hopper slot rules, components kept, nothing lost); `EntityHandle.velocity()` / `setVelocity(Vec3)` (also sent to
  tracking clients) / `onGround()` / `ageTicks()` / `itemStack()` / `extendItemLifetime()` / `remove()`; `ItemHandle.drop(Location, count)`;
  `Player.creative()` and `sneaking()`; new record `Vec3`. See docs/hooks.md, "Block states, containers, item entities and velocity".
  Built for the Arborworks `conveyors` mod, which proves them on a real server in its `check.sh`.
- **Test bot:** a `break <dx> <dy> <dz> [seconds]` cue (`--events`) breaks the block at that offset, holding the dig for a survival break.
- **Player inventory, extra death drops, config reload.** `Player.inventory()` (occupied main slots as `ItemView`, now with
  a `slot`), `Player.shrinkSlot(slot, n)`, `ItemHandle.matches(ItemView)` (#33); `PlayerDeath.addDrop(item, count)` and
  `Player.dropItem(item, count)` (#34); `ModConfig.reload()`, `ModConfig.onReload(callback)` and the operator command
  `/arbor reload <mod>` (#35, permission level 3; `onConfigChanged` also fires). Default methods throw "needs Arbor 0.8.0
  or later" on an older Arbor.

- **Live images and key polling; a Strata game inside Minecraft.** `Client.liveImage` (a texture a mod refills from any
  thread, uploaded on the render thread; 512 px a side, 8 open, 30 updates a second), `UiCanvas.liveImage` and
  `Client.isKeyDown`. New example `examples/strata-arcade` renders a Strata game headless and shows it in a UI screen
  (key K). Default methods throw "needs Arbor 0.8.0 or later" on an older Arbor. Proof:
  `scripts/client-steps-strata-arcade.sh`. See docs/ui.md.

## 0.7.0 (2026-12-12)

- **UI tree (U1c): images, tooltips, enabledIf/visibleIf.** `Ui.image` (PNG from the mod jar via `ModContext.resource`,
  or an existing texture id), `.tooltip`, `.enabledIf`, `.visibleIf`; image limits and texture budgets, a placeholder
  plus one log line on failure, textures released on close (new `screen_removed` hook). `Node` gains compatible fields.
  The example client mod gets a sixth key (Z). Proof: `scripts/client-steps-ui-images.sh`.
- **UI canvas pose, clips and player model (U2b).** `UiCanvas` gains `push`/`pop`, `translate`, `scale`, `rotate`,
  `pushClip`/`popClip` (nested clip regions, intersected with the canvas rectangle), `item(itemId, x, y, scale)` and
  `player(x, y, width, height, scale, lookX, lookY)` (the local player's model, drawn the way the inventory screen draws it; it
  does nothing outside a world). Limits: pose depth 12, clip depth 8, one scale factor within 1/16..16, a combined scale of
  at most 64x; breaches throw `IllegalArgumentException` or `IllegalStateException` into the painter (logged once, the
  frame's drawing skipped). Pushes a painter leaves open are closed after it returns, with one log line; pops without a push
  are ignored with one log line. Pose calls do not count against the 2000-primitive budget. Default methods throwing "needs Arbor
  0.7.0 or later". `check.sh` samples the screenshot's pixels to prove an overflowing draw never leaves the canvas rectangle.
- **UI canvas (U2a): custom drawing in a UI screen.** `Ui.canvas(width, height, painter)` reserves a rectangle in the
  tree; every frame the painter gets a `UiCanvas` (origin at the rectangle's top-left) with `fill`, `fillGradient`,
  `outline`, `text` (scale, shadow, wrapping), `texture` (vanilla or mod-jar texture ids) and `item`. No game types,
  GL state or pipelines reach the mod; a screen may draw 2000 primitives per frame, after which draws are ignored with
  one log line. `ClientEvents.onScreenDraw(Consumer<UiCanvas>)` draws over any Arbor-made screen. Compatibility: both
  are default methods that throw "needs Arbor 0.7.0 or later" on an older Arbor. Drawing is clipped to the canvas
  rectangle by the game's scissor (U2b below). The example client mod gains a `canvas-demo` key (V), its seventh;
  `check.sh` proves it on a real client (`scripts/client-steps-ui-canvas.sh`). See docs/ui.md.
- **Permissions and rich text (A9).** `Player.hasPermission(node)` / `hasPermission(node, defaultLevel)` and
  `CommandBuilder.permission(node, defaultLevel)` (also `CommandSender.hasPermission(node, level)`): a node defaults
  from the operator level (an undeclared node needs level 2) and `config/arbor-permissions.properties` overrides it per
  player name or uuid and per group (`player.Alice = shop.use, -shop.admin, mail.*`, `group.staff = ...`,
  `group.staff.members = Bob, Carol`; `-` denies, a trailing `.*` is a wildcard, the group `default` holds everyone).
  The file is re-read when it changes, so no restart; a missing file means defaults and a malformed line is logged and
  skipped. A permissions mod replaces all of this by shipping a `PermissionProvider` through ServiceLoader. A command's
  node is checked each time it runs; the command tree a client already holds is refreshed on rejoin. `Text` is a
  builder (literal, colour name or `#rrggbb`, bold/italic/underline, click runCommand/suggestCommand/openUrl (http and
  https only), hover text, append) that `Player.sendMessage(Text)`, `CommandSender.reply(Text)` and
  `Server.broadcast(Text)` turn into the game's chat component by reflection (no game types in the API).
  Compatibility: every new method is a default method that throws `UnsupportedOperationException("... needs Arbor 0.7.0
  or later")` on an older agent. `check.sh` proves on a real server that a node-gated command is refused for a
  level-0 bot, allowed after a properties override, refused again after a deny, and that a click/hover message reaches
  the bot with its `run_command` event.
- **UI tree (U1b): slider, toggle, cycle, tabs, list, item icons.** `Ui.slider/toggle/cycle/list/tabs/itemIcon` (with
  `Tab` and `ListItem`) join the declarative screens; `UiState` gains `flag`, `index`, `setNumber`, `setFlag`,
  `setIndex`, and `onChange` works for every widget with an id. The agent builds `Checkbox`, `CycleButton`,
  `ItemDisplayWidget` and a generated `AbstractSliderButton` subclass; tabs and lists are built from buttons. New
  limits: 256 options or rows, 16 tabs, icon counts 1 to 99. Compatibility: all additions are default methods that
  throw "needs Arbor 0.7.0 or later" on an older Arbor. The example client mod gains a `ui-widgets` key (I). `check.sh`
  proves slider, toggle, cycle, tabs, list and icons on a real client (`scripts/client-steps-ui-*.sh`). See docs/ui.md.
- **Data mods (D1): a mod with no code.** A folder in `mods/` (or a jar) with an `arbor-mod.json` defines virtual
  items, shaped and shapeless recipes, simple commands (reply text, permission level, give an item) and event rules
  (cancel a block break of X in dimension Y, a join message, give an item), all through the existing API; no new game
  hooks. They load next to jar mods, are listed in `/arbor` and on the Mods screen, and one with a mistake is skipped
  with a readable `file: $.json.path: message` line while the rest load. The agent gained a small strict JSON reader
  (no dependency). Format: [docs/data-mods.md](docs/data-mods.md); example `examples/data-mod-hello`, proven on the
  real server by `scripts/run-test-server.sh`.
- **`ClientWorld.topHeight(x, z)`.** The y of the top block of a loaded column (water surface over a lake), within the
  same 256-block range as `topColor`, for shading a map by slope; `Integer.MIN_VALUE` when unknown (and the default on
  an older loader). `scripts/test-server-lib.sh` reads `ARBOR_LEVEL_TYPE`, `ARBOR_LEVEL_SEED` and `ARBOR_STRUCTURES`
  so a test server can use a normal world.
- **Minimap core: `Client.world()`, `HudCanvas.image`, server feature policies.** Everything a client minimap mod
  needs, with no new bytecode hook. `Client.world()` is a read-only view (position, yaw, dimension and
  `topColor(x, z)`, the surface map colour of loaded chunks within 256 blocks; no caves, underground or entities, so no
  X-ray). `HudCanvas.image(argb, w, h, x, y, scale)` draws a pixel array through a budgeted dynamic texture (at most
  256x256, 4 slots per mod, uploaded only when the pixels change). A server can set feature policies
  (`Network.setFeaturePolicy("minimap", "off")` or `config/arbor-policies.properties`), which Arbor clients read with
  `Client.serverPolicy("minimap")`; a client mod should obey the policy and tell the player why a feature is off. The
  policies ride on a new `arbor/policy` message sent after the `arbor/caps` reply (which stays `ui=<n>`), so old clients and servers ignore them and still agree on server screens. HUD image textures are released on the title screen, when a mod fails, and have collision-free names; `ClientWorld` reads the live level and player on each call and does not remember unloaded chunks. The new interface methods are
  defaults that throw `UnsupportedOperationException("... needs Arbor 0.7.0 or later")` on an older Arbor. The example
  client mod draws a 32x32 corner map (key `N` asks the example server mod to flip the policy). Proven by `ModRobustnessTest`
  rows and `check.sh` on a real client (`scripts/client-steps-minimap.sh`, screenshot `docs/media/ui-minimap-core.png`).

- **Server screens (U3b): `Player.openScreen(UiScreen, ScreenEvents)`.** A server mod can open a UI tree screen on one
  player's Arbor client and receive its clicks and submitted text fields (`ScreenEvents`, `ScreenSession` with
  `setText`, `replace`, `close` and a status such as `NO_ARBOR` for clients that cannot show it). The agent checks every
  event (unknown or closed session, sequence, size, widget ids, 20 events a second, clamped values) and drops and logs
  abusive input; the client closes the screen when a message does not decode. Compatibility: `openScreen` is a default
  method that throws "needs Arbor 0.7.0 or later" on an older Arbor. The example mod gains `/hello-ui`. Proven by
  `ServerScreensTest`, a real client (`scripts/client-steps-server-screen.sh`) and forged events against a real server
  (`join_bot.py --forge-ui`). See docs/ui.md.
- **Server screens, step 1 (U3a): wire codec and capability negotiation.** Internal groundwork, no screens open yet
  and no public API change. The agent gained a bounded binary codec for the server-driven screen messages (open,
  update, replace, close, and the click/change/submit/close events) with hard limits checked while reading (size,
  depth, node count, string length, option counts, unknown node or message types, wrong version), so hostile or
  broken input is refused with a reason. Arbor clients and servers now also exchange `ui=<version>` on a new
  `arbor/caps` channel after the hello; vanilla clients, old Arbor clients and old servers ignore it and keep working
  (the hello is unchanged). Proven by `UiWireTest` (round trips, malformed input, fuzz), `ModRobustnessTest` rows and `check.sh`.

- **UI tree (U1a): `Client.openScreen(UiScreen)`.** Screens are described with `Ui.column/row/grid/frame/label/button/
  textField/spacer`; the agent builds real `LinearLayout`/`GridLayout`/`Button`/`EditBox` widgets from the tree, scrolls
  it when it does not fit, and checks limits (depth 12, 2000 nodes, unique ids). `UiState` reads field values;
  `UiHandle` can replace the tree or close the screen. Compatibility: `openScreen(UiScreen)` is a default method that
  throws "needs Arbor 0.7.0 or later" on an older Arbor; `ModScreen` is unchanged. The example client mod gains a
  `ui-demo` key (U) and `check.sh` proves the screen on a real client (`scripts/client-steps-ui-layout.sh`). See docs/ui.md.

- **Screen hooks (U4a): `ClientEvents.onScreenBuilt(ScreenKind, ScreenBuildContext)`.** A client mod can add buttons to
  the title, pause and options screens (`ScreenKind.TITLE`, `PAUSE`, `OPTIONS`). `ScreenBuildContext.addButton(label,
  corner, width, onClick)` places the button in a screen corner and slides it past any vanilla widget it would overlap;
  it returns false when no free spot exists. The Arbor Mods button now uses the same path, and a new internal hook
  `options_screen_built` covers `OptionsScreen.init`. Compatibility: `onScreenBuilt` is a default method that throws
  "needs Arbor 0.7.0 or later" on an older Arbor. The example client mod adds a "UI demo" button to all three screens
  (config `screen-buttons`), and `check.sh` proves presence, clicking and no overlap on a real client
  (`scripts/client-steps-screen-hooks.sh`). Only buttons are supported in this step; Ui nodes are not. See docs/ui.md.
- **Mods in any language (polyglot P1): WebAssembly host, API schema, AssemblyScript example.** A new optional mod,
  `wasm-host.jar`, loads `mods/*.wasm` (Chicory 1.7.5, Apache-2.0, bundled) into a sandbox: ABI version 1 offers log,
  commands with a reply, and the before-explosion event (read the block list, spare blocks, cancel). Calls run on the
  server thread under a fuel limit, a wall-clock limit, a memory cap and a strike count, so an infinite loop is stopped
  and logged and the tick goes on (`config/wasm-host.properties`). Removing a Wasm mod leaves a loadable world (it
  registers nothing). `examples/wasm-assemblyscript/` is a demo mod (AssemblyScript 0.28.21, Apache-2.0; the built
  `.wasm` is checked in; `check.sh` rebuilds it when npm is present). `docs/api-schema.json` is a language-neutral
  description of the API generated by reflection (`./gradlew apiSchema`; `check` fails when it is stale); the `api`
  module now compiles with `-parameters` so the names are in it. Docs: `docs/polyglot.md` (first mod) and
  `docs/design/polyglot.md` (all tiers, limits, open questions). `check.sh` proves on a real 26.3 server that the wasm
  command answers a bot and TNT in the protected box is cancelled. No API change.

## 0.6.0 (2026-12-12)

- **Recipes (A7): crafting recipes, with virtual results.** `Content.shaped(id, result, count, pattern, key)`,
  `shapeless(id, result, count, ingredients...)` and `recipe(id, RecipeSpec)` add crafting recipes; call them in
  `onLoad`. Each mod's recipes are written as vanilla recipe JSON into a data pack `arbor/<mod>` (under `arbor-packs/`
  beside `mods/`) that the server finds with its own packs, so `/datapack list` shows it and `/recipe` and the recipe
  book know the recipes. A result may be a virtual item: the crafted stack carries the same components `give` puts on
  it. Ingredients are game items or item tags (`#minecraft:planks`); a virtual item cannot be an ingredient (a
  recipe matches by item type). `Player.awardRecipes(ids...)` unlocks recipes in a player's recipe book. A recipe whose
  result is unknown is left out with a log line, not an error. Removing the mod leaves the world loading: the game
  warns once that the pack is missing, logs one `Tried to load unrecognized recipe ... removed now.` ERROR line per mod
  recipe a player knew, and drops those recipes from the recipe book (a one-time cleanup; the removal check expects it). Compatibility: all new methods are
  default methods; `RecipeSpec` is a new record. `check.sh` proves on a real server that the pack is enabled, its three
  recipes decode (a virtual and a vanilla result) and can be given; the unit tests pin the recipe JSON and refuse bad specs.
- **Mods screen:** shows the Arbor version; client mods read "Name  v1.2  id" (grey details); mods that were found
  but **not loaded** are listed in red with the reason (missing or too-old dependency, needs a newer Arbor, duplicate
  id, crashed in onLoad, ...) instead of only in the log; an empty list says where mods go; the server's list is
  headed "On this server"; a new **Open mods folder** button opens the folder in the system file browser.
- **Mods button:** reads "Mods (N)" and carries a red "!" when a mod did not load.
- **Arbor server toast:** joining an Arbor server shows a toast (top right, the game's own kind) with the server's
  mod count and ids, so it is clear the server runs Arbor before opening the Mods screen.
- **Desktop app:** when the Minecraft Launcher is open and the Arbor installation still has to be added, the app
  offers to close the launcher and reopen it with Arbor (before, it only said to close it and click again).

- **Food (A6): edible virtual items and head textures.** `ItemSpec.food(nutrition, saturation)` makes a virtual item
  edible; `alwaysEdible()`, `eatSeconds(s)`, `drink()`, `useRemainder(item)` and `consumeEffect(effect, seconds,
  amplifier[, chance])` refine it (each needs `food` first). `ItemSpec.profileTexture(base64)` sets a player-head skin,
  shown when the model is `minecraft:player_head`, so a cookery dish can look like a pie without a resource pack. The
  components are vanilla data (`food`, `consumable`, `use_remainder`, `profile`) built by the game's own codecs, so
  any vanilla client eats the item. Compatibility: `ItemSpec` gains two record components; the old six-argument
  constructor is kept, and existing specs carry no food. `check.sh` gives hello-arbor's Berry Pie to the join bot and
  reads the four components back from its saved inventory; the unit tests pin the component JSON and refuse bad values.

- **Data (A5): named files, atomic multi-key writes, known players.** `ModContext.data(name)` is one more data file
  for a mod (`arbor-data/<mod>/<name>.properties`, name 1 to 64 of `a-z 0-9 _ -`; `"server"` is `serverData()`), so
  large data such as claims gets its own file. `DataStore.setAll(Map)` (a null value removes its key) and
  `removeAll(Collection)` change several keys in one temp-file-plus-rename save: after a crash either every change is
  on disk or none is (closes #40). `ModContext.knownPlayers()` is the UUIDs this mod holds non-empty player data for,
  online or not. A store that becomes empty now deletes its file instead of keeping a comment-only one.
  Compatibility: all new methods are default methods (existing `DataStore` and `ModContext` implementations still
  compile; the `DataStore` defaults write key by key). `check.sh` proves them on a real server (hello-arbor keeps a
  `starts` file with `setAll`/`removeAll` and sees the join bot as a known player after a restart); the unit tests
  cover atomic writes, unchanged writes, null keys, bad names and per-mod known players.

- **Commands (A4): subcommands, aliases, choices.** `CommandBuilder.literal(name, c -> ...)` adds a literal subcommand
  with its own arguments, `permission(level)` and handler, and nested literals (`/nations config set <key> <value>`);
  each literal is a real node in the client's command tree, so tab completion shows it, and a player below its
  permission level does not see it. `CommandBuilder.register()` registers a command that has only subcommands (`executes`
  still registers one with a handler for the bare `/name`). `CommandBuilder.alias(String...)` and `Commands.alias(alias, target)`
  give a command a second name (a Brigadier redirect that keeps the target's permission). `ArgType.choice("a", "b")` is an
  argument restricted to a fixed set of words, tab-completed from the set (`CommandBuilder.argument(String, Choice)`
  and `optionalArgument(String, Choice)`); anything else is refused with the game's red error and the handler does not
  run. Compatibility: `ArgType` stays an enum (a new static method, no new constant, so `switch` statements and
  `ArgType.WORD` in existing mods are unaffected), the new `CommandBuilder` and `Commands` methods are default methods
  (existing implementations still compile and link), `Choice` is a new record, and existing commands register and run
  exactly as before. `check.sh` proves each on a real server: literal dispatch, arguments under a literal, two-level
  literals, a level-2 literal refused to a level-0 bot and absent from its command tree (present after `op`), both alias
  forms, an accepted and a refused choice, and the tab completion answers.

- **World protection (A8): explosions, pistons and fire.** Three cancellable events: `Events.onBeforeExplosion`
  (`ExplosionEvent`: `dimension()`, `center()`, `radius()`, `source()`, and a live `blocks()` list; remove entries to spare
  single blocks, `cancel()` spares all of them and starts no fire, entities in the blast are still hurt),
  `Events.onBeforePistonMove` (`PistonMoveEvent`: `pos()`, `direction()`, `extending()`, `moved()`, `destroyed()`;
  `cancel()` makes the piston fail like one blocked by obsidian) and `Events.onBeforeFireSpread` (`FireSpreadEvent`:
  `pos()`, `blockId()`, `kind()` of `"ignite"` or `"burn"`, `from()`; `cancel()` leaves the block alone; fire placed by a
  player is not reported). The three are default methods that throw `UnsupportedOperationException` ("needs Arbor 0.6.0
  or later") on an older Arbor. New hook kind `GATE_CALL` (turns an int or boolean call result into 0 on cancel).
  hello-arbor has a `protect-box` setting that uses all three; `check.sh` proves on a real server that TNT, a powered
  piston and spreading fire leave protected planks alone and change the same set-up outside the box.

## 0.5.0 (2026-12-11)

- **Check:** the plain-game removal stage ignores Minecraft Services Discovery warnings (`discovery.minecraftservices.com` not resolvable), which come from offline DNS, not from the world.
- **Test client script:** `ARBOR_HELLO=0` runs `run-test-client.sh` without the hello-arbor example mods, so doc screenshots show only the mods under test; it waits for Arbor's own join and network lines instead.
- **Docs:** in-game screenshots in the getting-started guide, hooks and mod-metadata docs, and a "Mods built on Arbor" gallery in the README (kdr, mailboxes, economy); `scripts/client-steps-doc-shots-guides.sh` and `scripts/client-steps-doc-shots-gallery.sh` retake them.
- **Combat and chunk API (A1):** `DamageEvent.attacker()` (the entity responsible, `DamageSource.getEntity`, e.g. an
  arrow's shooter) and `directAttacker()` (`getDirectEntity`, e.g. the arrow), both default-empty `Optional<EntityRef>`
  so existing implementations still compile. `BlockEvent.dimension()` and `chunk()`; new record `ChunkPos(dimension, x, z)`
  with `Location.chunk()` and `BlockPos.chunk(dimension)` (floor division by 16, right for negatives). `check.sh`
  proves each on a real server. Source note: `BlockEvent.dimension()` is abstract, so a mod that implements
  `BlockEvent` itself must add it (mods only receive these events).
- **Entity handles (A2):** new `EntityHandle` (an `EntityRef` you can change): `location()`, `alive()`, `teleport(Location)`,
  custom name (`customName()`, `setCustomName`, `clearCustomName`, name visibility), `persistent()` / `setPersistent(boolean)`
  (mobs only, false for anything else), `aiEnabled()` / `setAiEnabled(boolean)` (`Mob.setNoAi`, mobs only), `invulnerable()` /
  `setInvulnerable(boolean)` and scoreboard tags (`tags()`, `addTag`, `removeTag`, `hasTag`). `Server.entity(UUID)`,
  `Server.entitiesNear(Location, radius)` and `Server.spawn(typeId, Location)` return them; all three are default methods
  (empty), so existing `Server` implementations still compile. `check.sh` proves each on a real server.
- **Cancellable entity interact (A3):** `Events.onBeforeEntityInteract(Consumer<EntityInteractEvent>)` fires when a player
  right-clicks an entity (`Player.interactOn`), before the entity or the held item reacts. `EntityInteractEvent` gives
  `player()`, `target()` (an `EntityHandle`), `hand()` and `item()`; `cancel()` makes the game answer "nothing happened"
  (no milking, shearing, saddling, name tags, trading or item-frame rotation). The method is a default no-op, so existing
  `Events` implementations still compile. `onEntityInteract` (observe only) is unchanged and still fires first.
  `ItemUseEvent.target()` was not added: an item used on an entity never reaches `ServerPlayerGameMode.useItem` (the game
  handles it in `interactOn`), so `onBeforeItemUse` cannot know an entity; use `onBeforeEntityInteract`. `check.sh`
  proves a cancelled and an allowed name-tag click on a real server.

## 0.4.0 (2026-12-11)

- **Arbor desktop app (Windows):** (`arbor-app.ps1` in the dist zip): `-Install` puts Arbor in `%LOCALAPPDATA%\Arbor` with a desktop and Start-menu icon; a click adds or refreshes the launcher installation "Arbor (Minecraft 26.3)", selects it and opens the official Minecraft Launcher. Other installations are kept as they are, with a backup; `-Uninstall` removes it again.
- **API gaps found by the first ported mods:** `Player.takeArbor(arborId, count)` / `countArbor(arborId)` remove and
  count virtual items by their `arbor_id` (plain stacks of the stand-in item are never taken, which `take` could not
  promise); `Player.shrinkHeld(count)` removes from the main-hand stack; `PlayerDeath.killer()` is the player who
  caused the death (projectiles count as their owner); `Server.playerId(name)` finds a player who has joined before,
  online or not, from the user cache (case-insensitive). `PlayerDeath` gained a fourth record component; its old
  three-argument constructor stays (source compatible; mods that read it are unaffected, a mod that was compiled
  against 0.3.0 and calls the old canonical constructor still links). `check.sh` proves each on a real server.
- **Docs:** README, getting-started, mod-metadata and registries-phase0 now reflect lossless registered items and `registerBlock` (0.3.0).
- **Server check:** the item steps clear the dropped items and the bot's inventory first; the bot respawned on its own
  drops and could pick one back up into its hand (a flaky failure under load).
- **Client check:** after leaving the server, the title-screen step clicks Back until the title screen is shown again;
  leaving reloads the game's resources, and on a busy machine the fixed wait was too short.
- **Test client script:** `run-test-client.sh` no longer depends on the order of the server mod list in the network hello check.
- **HUD stacking:** HUD text and fills that several mods draw at the same spot are stacked per frame (`HudStack`, `StackedHud`) instead of overlapping; bottom anchors stack upward.
- **Missing bridge jar:** a missing `arbor-bridge.jar` next to `arbor-agent.jar` now stops startup with a readable message instead of a bare `NoClassDefFoundError` (startup moved to `ArborBoot`).

## 0.3.0 (2026-12-08)

- **Registered blocks (EXPERIMENTAL, phase 0 measured):** `content().registerBlock(id, BlockSpec)` (needs
  `experimental=registries`) adds a real block with one state, appended after the 35723 vanilla states, plus a
  block item, in the same `registries_open` window as registered items, on server and Arbor client. Measured on the
  real 26.3 server: with the mod removed the plain game loads the world, logs one `Recoverable errors when loading
  section` ERROR per affected section and turns **only the unknown block into air** (neighbours, containers and
  terrain kept); the next save makes that permanent. A vanilla client is disconnected (decode error on the block
  update). `docs/registries-phase0.md`, "Phase 0 for blocks". No block entities, shapes or sounds; no loot table.
- **Server hooks for dsh-link:** `events.onWorldSaved` (once per full save: autosave, `/save-all`, the save on stop
  with `shutdown() == true`), `events.onAdvancement` (player, advancement id, title; once when it becomes done),
  `events.onServerEmpty` (the last player left; not during shutdown), `server.stats()` (`ServerStats`: tps over 20
  ticks, mspt, players online/max, uptime seconds) and `server.playersOnline()`. The example mod logs each;
  `check.sh` proves them on a real server. `check.sh` also adds gson and DataFixerUpper to the verifier libs.
- Ready for a public repo: CONTRIBUTING.md (clean room, running `check.sh` with your own game files and EULA
  file, save safety), the Arborworks logo (CC0) in the README, and no links to private tooling.
- **Releases:** `.github/workflows/release.yml` builds and publishes a GitHub release when a `v*` tag is pushed,
  on a hosted runner and without game files: `./gradlew releaseAssets` writes `build/release` (the dist zip,
  `arbor-agent.jar`, `arbor-bridge.jar`, `arbor-api-<version>.jar`, `SHA256SUMS`); the release notes are the
  CHANGELOG section of the version (`scripts/release-notes.py`, unit-tested); `scripts/check-release-version.sh`
  checks tag, build version, `Versions.ARBOR` and CHANGELOG agree. Actions are pinned by commit SHA.
- **Docs for mod authors:** `docs/versioning.md` (what is stable, what is experimental, game versions, the
  release checklist) and `docs/getting-started.md` (a first mod from zero, standalone Gradle build against the
  release api jar with a pinned sha256). The tutorial mod is `examples/getting-started` (`greeter`); it is
  compiled by `check`, its doc snippets are verified against the source (`scripts/check-doc-snippets.py`), the
  standalone build is rebuilt from `build/release` (`scripts/test-standalone-build.sh`), and the dist-zip server
  run loads it, runs `/greet` and checks its config file.
- **Registered items are experimental:** a mod opts in with `experimental=registries` in
  `arbor-mod.properties` (otherwise `registerItem` throws).
- **Registered items are saved losslessly (stand-ins):** every stack of a registered item is written as its
  `ItemSpec.standIn` (a vanilla item, now required and validated) named like the item, with the identity in
  `custom_data.arbor_reg`, and read back as the registered item. Removing the mod leaves vanilla stand-ins in
  inventories, ender chests, chests, barrels, shulker boxes (nested too), dropped items and item frames; nothing
  is dropped and the plain game logs no warning. Done in the `ItemStack` and `ItemStackTemplate` record codecs
  only (new hook kinds `WRAP_INDY`, `REWRITE_ARGS`; `ArborBridge.wrapFunction`/`rewriteArgs`); the network
  codecs are untouched. Not covered: per-player statistics and advancement data keyed by item id. See
  docs/hooks.md "Lossless registered items".
- **Login-phase registry gate:** a client that lacks the server's registered items is refused during the
  configuration phase (new hooks `config_started`, `before_config_finish`) with a readable message, before the
  player is placed in the world and before any inventory or item is sent; the Arbor client answers the query
  there. The in-game gate stays as a second line.
- **Install and distribution:** `./gradlew dist` builds `build/dist/arbor-<version>.zip` (agent, bridge,
  example mods, `start-server.sh`/`.bat` with a Java 25 check and no EULA handling, `arbor-launcher-args.py`/`.ps1`
  that print the JVM argument for the official launcher, `README-INSTALL.md`, licence; reproducible, no game
  files). `check.sh` unit-tests the argument quoting and runs the unpacked zip's start script on the real
  server (path with a space); the real-client harness now takes its `-javaagent` argument from the same tool.
- **Registered items (design A1, items only):** `content().registerItem(id, spec)` in `onLoad` adds a real entry to
  the game's item registry on the server and on the client (new internal hook `registries_open`, the entry of
  `BuiltInRegistries.freeze()`), so `/give @p mod:thing` works. The same mod and ids must be on both sides; a
  server with registered items removes a player who lacks them with a readable message (`arbor/registry`
  handshake, `-Darbor.registry.grace-ticks`). A vanilla client cannot hold such an item (it disconnects with a
  decoder error); a world with registered items loads on the plain game with stand-ins (see above). New example mod `hello-registry`.
  See docs/registries-phase0.md.
- **Per-player sidebar:** `player.sidebar()` shows one player their own title and lines, by packets to that
  player's connection only (the shared scoreboard and other players are untouched). Clearing gives the slot
  back to `server.sidebar()` when that is showing. `server.sidebar()` works as before.
- **Mods screen scrolls:** a `ModScreen` taller than the window scrolls with the mouse wheel (game
  `ScrollableLayout`, with a scroll bar); the Mods screen no longer cuts lists at 6 lines. New `ModScreen`
  builder methods: `field` (an edit box), `formButton`, `footerButton`, `footerFormButton` (buttons that stay in
  view). `ModScreen.Button` now carries an action that gets the field values.
- **Generated config screens:** a mod with a config file and no config screen of its own gets "Configure" in the
  Mods screen: an edit box per property and Save, which writes `config/<id>.properties` and calls the new
  `ArborMod.onConfigChanged(ModConfig)`.
- Playtester smoke: the Nether teleport command is typed again (into a cleared field, after a pause) on each
  attempt, so a first character dropped on a loaded machine no longer fails the smoke.
- Tests: `tests/mods/config-demo` and `tests/mods/filler-mods` (client mods for the Mods screen run, in
  `build/client-test-mods`), `scripts/client-steps-mods-scroll.sh`, a second real-client run in `check.sh`, and
  a second bot in the server run for the per-player sidebar.

## 0.2.0 (2026-12-07)

- **Virtual item models are optional** (decision): servers that use them should push their pack; without a
  model an item looks like its stand-in for everyone. No per-player rewriting.
- **Mod metadata and load order:** an optional `arbor-mod.properties` in each jar (id, version, name,
  description, authors, `requires-arbor`, `depends`, `optional-depends`). Dependencies load first, then
  mods load by id, no longer by jar file name. A duplicate id, a too-new `requires-arbor`, a missing or
  too-old dependency, or a cycle skips that mod with one log line, and the other mods still load.
  `ModContext.modInfos()`, `modInfo(id)` and `arborVersion()` expose the metadata.
- **Isolation:** a mod that fails in its entry point, `onLoad`, a listener, command, task, key callback
  or network handler is logged as `mod X failed in <where>`, rate limited. Other mods and the game keep
  running.
- **Services between mods:** `context.services().provide(Class, impl)` and `lookup(Class)`.
- **Client:**
  - a Mods button on the title screen and the pause menu, opening a Mods screen with the client mods
    and the server's mods, and per-mod config screens (`registerConfigScreen`);
  - HUD anchors, fill, text scale and shadow in `HudCanvas`;
  - `onJoinWorld` and `onLeaveWorld`;
  - `ArborMod.name()` and `version()`, and `Client.openModsScreen()`.
- **Server reach:**
  - cancellable `onBeforeBlockInteract` and `onBeforeContainerOpen`, plus `onContainerOpen`;
  - `onPlayerMove`, checked every 5 ticks, with `onEnterArea` and `onLeaveArea` over a `Box`;
  - `Server.bossBar(id)` and `Server.sidebar()`, which vanilla clients show with no client mod;
  - a new hook kind, `CANCEL_ENTRY_SLOTS`.
- The agent's version is 0.2.0, and `check.sh` fails if it differs from the build version.
- Test bot: the interact cue targets the pig by its entity type. The events run waits up to 60 s.
- The real-client check pushes the test resource pack and accepts it through a written `servers.dat`
  entry (no prompt): the virtual ruby renders with its own model, asserted by the hotbar pixel.

## 0.1.0 (2026-12-07)

First tagged version. Target: Minecraft 26.3 (Java 25), server and client.

- **Loader:** a Java agent loads mods from `mods/` and injects hooks with the JDK's class-file API.
  Hook kinds: entry, void return, true return, cancel at entry (incl. a float amount), before a call
  (also on another class), object return. It fails open per class.
- **Server API:** 17 events (5 cancellable), commands with arguments and permissions, config,
  scheduler, per-player and per-server data, messages, teleport, `Player` item access (`heldItem`,
  `give`, `take`).
- **Network:** named channels between server and client mods over the game's custom payloads, with a
  hello handshake. Vanilla clients and servers never act on Arbor traffic.
- **Client API:** events, HUD text, key bindings (real game key mappings: listed in Controls,
  rebindable, saved), chat and action-bar output, simple mod screens (a `Screen` subclass generated
  at runtime).
- **Virtual items (design A0):** mod items on vanilla stand-ins, identified by `custom_data`
  `arbor_id`. Nothing is registered; a world stays valid on the plain game with the mod removed.
- **Checks:** `./check.sh` covers offline transform, verify and dispatch tests; the real 26.3
  server driven by a scripted protocol bot (four runs, incl. one on the plain game); and the real
  26.3 client on Xvfb driven with xdotool (network round trip, keys, screen, Controls rebinding,
  the showcase). The same check runs in localci on every PR.

Known open item: the missing-model texture for virtual items on clients without the pack (owner
decision pending; see docs/registries-phase0.md).
