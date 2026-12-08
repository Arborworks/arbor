# Changelog

## Unreleased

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
  `arbor-mod.properties` (otherwise `registerItem` throws), and every registration logs that removing the mod
  later deletes those items from worlds.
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
  decoder error); a world with registered items still loads on the plain game, which drops only the unknown
  stacks with a warning. New example mod `hello-registry`. Blocks: analysis only, not built.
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
