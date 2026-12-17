<img src="docs/media/logo/arborworks-logo.svg" alt="Arborworks logo" width="96" align="right">

# Arbor

A clean-room modding framework for Minecraft: Java Edition. A Java agent (`java.lang.instrument`)
loads mods from a `mods/` folder and injects a few event hooks into the official, unmodified
server or client jar as it loads, using the JDK's own class-file API. One agent jar and one mod
API serve both sides.

Status: early, **server-first**. Target **Minecraft 26.3** (unobfuscated, needs **Java 25**); the
agent reads the game version and only hooks versions it knows (26.4 gets its own table once released).
- Server: events (the table below lists them all; the `onBefore...` ones are cancellable),
  including player death and respawn, entity death, entity interaction, player moves and areas, boss bars and a
  sidebar that vanilla clients show, and item access on
  `Player` (`heldItem()` with the `arbor_id` custom-data key, `give`, `take`, `takeArbor`, `countArbor`, `shrinkHeld`), commands with arguments and permission levels,
  per-mod config, a tick scheduler, persistent per-player and per-server data, messages (chat,
  action bar, title), teleport across dimensions and permission checks, proven on a real
  26.3 server by `./check.sh` with a scripted test client. The chat format, mount and breeding events (0.9.0)
  have offline checks only so far.
- First real mod: `homes` (`/sethome`, `/home`), in its own repo ([Arborworks/homes](https://github.com/Arborworks/homes)), built on the
  public API only against an Arbor checkout (see "Mods in other repos" below).
- Network: `context.network()`, named channels between a server mod and a client mod over the game's
  own custom payloads (vanilla players are never sent anything), with a hello handshake; proven
  between the real server and the real client (see docs/hooks.md, "Network").
- Client: events (table below), HUD text, keys (real game key mappings, rebindable in Controls), chat/action-bar
  output and mod screens, proven offline against the real 26.3 client jar (transform +
  verifier, and dispatch) **and on the real 26.3 client**: `./check.sh` launches it on a virtual
  display (Xvfb, Mesa software OpenGL), joins it to the test server and waits for the proof lines;
  `scripts/client-steps-keys-screens.sh` drives keys, the mod screen and rebinding with xdotool, and
  `scripts/client-steps-mods-screen.sh` the Mods button and screen, config screens, HUD anchors and join/leave events.
  No check runs `onScreenDraw` or the client events added in 0.9.0 (marked in the table) in the real client yet.
- Mod-set sync ([docs/mod-set-sync.md](docs/mod-set-sync.md)): a server lists the client mods it expects in `client-mods/`; a joining client gets a 12-character fingerprint and per-mod hashes, sees what is missing, different or extra, and can accept a one-click fix that downloads the server's jars (hash-verified, from the server's own endpoint or a mirror), backs up its mods and applies them at the next launch, rolling back if the game fails to start. Server policy `allow`, `warn` or `require`. Nothing is ever deleted.
- Data mods: a mod with no code. A folder or jar with one `arbor-mod.json` adds virtual items, recipes, simple commands and event rules; a bad one is skipped with a readable message ([docs/data-mods.md](docs/data-mods.md), example in `examples/data-mod-hello`).
- Virtual items (design A0, [docs/design-registries.md](docs/design-registries.md)): a mod defines an item backed by a vanilla stand-in item (name, lore, `item_model`, stack size) and gives it to players; nothing is registered, a vanilla client holds it, and a world stays valid without the mod. Proven on a real server including mod removal ([phase 0 findings](docs/registries-phase0.md)). **Virtual blocks** (0.8.0, `Content.virtualBlock`): a vanilla stand-in block in the world plus an identity record Arbor keeps beside it in `arbor-data/` (written atomically, dropped when the block is changed by anything else), with place/use/break handlers; breaking drops the mod's item, and a world without the mod is a plain vanilla world with the stand-in blocks (kill -9, copy and removal tests in `scripts/run-test-vblocks.sh`; see [Virtual blocks](docs/hooks.md#virtual-blocks-design-a0-phase-1b-arbor-080)). Items (and, experimentally, plain one-state blocks via `registerBlock`) can also be **registered for real** (`registerItem`: a new entry in the game's item registry on server and client, `/give` works; an Arbor client with the same mod is required, and since 0.3.0 their stacks are saved as vanilla stand-ins, so removing the mod leaves the stand-ins and the world loads without warnings, see [Lossless registered items](docs/hooks.md#lossless-registered-items-stand-ins); a registered block still becomes air when its mod is removed; see [phase 2-4](docs/registries-phase0.md)).
  A model is optional: without one the item looks like its stand-in; with one, servers should push
  their resource pack (clients without it see the missing-model texture; docs/hooks.md, "Virtual items").

- Showcase, all of it at once on the real client and server (`scripts/client-steps-keys-screens.sh`):
  key G on the client asks the server for a ruby over the network; the server mod gives the virtual
  `hello-arbor:ruby`; right-clicking it fires the server's item-use event, which knows it by `arbor_id`
  and answers; the client shows each answer on its HUD (red line). The test server pushes the test
  resource pack and the client's `servers.dat` entry accepts it, so the ruby renders with its own model
  (the check asserts the hotbar pixel). A client without the pack sees the game's missing-model
  texture instead; see docs/registries-phase0.md.

![Showcase: the server gave the virtual ruby (its pack model in hand and hotbar), answers on the client HUD](docs/media/showcase-ruby.png)

```mermaid
flowchart LR
    subgraph JVM["Game JVM (official, unmodified jar)"]
        direction LR
        A["arbor-agent.jar<br/>premain: version.json -> hook table"] -- "transforms classes<br/>as they load (in memory)" --> G["Game classes<br/>(server or client)"]
        G -- "ArborBridge.fire / cancel<br/>(bootstrap class path)" --> B["arbor-bridge.jar"]
        B --> E["EventBus + Scheduler"]
        E --> M1["mods/hello-arbor.jar"]
        E --> M2["mods/&lt;other mod&gt;.jar"]
        M1 & M2 -- "API: Player, Server, Commands,<br/>DataStore, Scheduler" --> R["GameAccess<br/>(reflection, javap-verified names)"]
        R --> G
    end
    M2 -. "side files" .-> D[("arbor-data/&lt;mod&gt;/<br/>players/&lt;uuid&gt;.properties")]
    M1 -. "config" .-> C[("config/&lt;mod&gt;.properties")]
```

| Side | Events (`context.events()` / `context.clientEvents()`) |
|------|--------|
| Server | `onServerStarted`, `onTick`, `onPlayerJoin`, `onPlayerLeave`, `onServerStopping`, `onBlockUse`, `onBlockBreak`, `onChat`, `onPlayerDeath`, `onPlayerRespawn`, `onEntityDeath`, `onEntityInteract`, `onAdvancement`, `onWorldSaved`, `onServerEmpty`; cancellable: `onBeforeBlockBreak`, `onBeforeBlockPlace`, `onBeforeChat`, `onBeforeEntityDamage`, `onBeforeItemUse`, `onBeforeEntityInteract`; server reach: `onBeforeBlockInteract` (cancellable: a door, chest or lever does not react), `onBeforeContainerOpen` (cancellable) / `onContainerOpen`, `onPlayerMove` (checked every 5 ticks), `onEnterArea` / `onLeaveArea`; `context.server().bossBar(id)` and `.sidebar()` show boss bars and a scoreboard sidebar that vanilla clients display; `player.sidebar()` shows one player their own lines; `context.server().holograms()` makes floating text and `context.server().models()` multi-part block/item models that can move, turn and animate (packet-only display entities, nothing saved in the world); `context.server().effects()` plays sounds (including custom ids from a resource pack) and spawns particles, to everyone nearby or one player; `onBeforeExplosion`, `onBeforePistonMove`, `onBeforeFireSpread` (cancellable, need Arbor 0.6.0); `onChatFormat`, `onBeforeMount` and `onBeforeEntityBreed` (both cancellable), `onEntityBreed` (need Arbor 0.9.0); `onEntityLoad` / `onEntityUnload` / `onEntityRemove` (entity events with per-entity data in `context.entityData(uuid)`); `server.chunkSurface(...)` reads a loaded chunk's top blocks in one call; `CommandBuilder.suggests(...)` gives tab completion from the server; `player.showDialog(...)` shows a form to an unmodified client (the entity load/unload/remove events, `holograms`, `models`, `effects`, `chunkSurface`, `suggests` and `showDialog` need Arbor 0.8.0, see docs/hooks.md) |
| Client | `onClientStarted`, `onTitleScreen`, `onClientTick`, `onClientStopping`, `onHudText`, `onJoinWorld`, `onLeaveWorld`, `registerKey`, `registerConfigScreen`; `onScreenBuilt`, `onScreenDraw` (need Arbor 0.7.0); `onChatReceived`, `onScreenOpened`, `onScreenClosed`, `onDimensionChanged`, `onPlayerListJoin`, `onPlayerListLeave`, `onWorldDraw` (need Arbor 0.9.0) (plus `Client.showMessage/showActionBar/openScreen/openModsScreen/closeScreen`) |

Cancelling (`event.cancel()`) makes the game take its own refusal path: a kept block is resent to
the client, a refused placement keeps the item, a dropped chat message reaches nobody
(docs/hooks.md has the bytecode details). If anything goes wrong inside Arbor, nothing is cancelled.

Commands:
```java
Commands commands = context.commands();
commands.register("ping", sender -> sender.reply("pong"));                      // plain /ping
commands.command("hello").optionalArgument("name", ArgType.WORD)                // /hello [name]
        .executes(sender -> sender.reply("Hi, " + (sender.args().has("name") ? sender.args().string("name") : sender.name())));
commands.command("poke").permission(2)                                          // operators (level 2+) and the console
        .argument("target", ArgType.PLAYER).optionalArgument("times", ArgType.INTEGER)
        .executes(sender -> sender.reply("poked " + sender.args().player("target").name()));
```
Argument types: `WORD`, `TEXT` (rest of the line), `INTEGER`, `PLAYER` (name or selector; the
game reports "No player was found" itself), and `ArgType.choice("a", "b")`: one of a fixed set of words,
tab-completed from the set; anything else gets a red error and the handler does not run (a static method
returning a `Choice`, so the `ArgType` enum is unchanged for existing mods). Permission levels are the game's operator levels 0-4;
players below the level do not even see the command. In a handler, `sender.player()` is the player
who ran it (empty for the console) and `sender.hasPermission(level)` checks a level.

Subcommands and aliases (`/pets tame`, `/pets rename <name>`, `/nations config set <key> <value>`): each literal
is a real word in the client's tab completion, can have its own arguments, `permission(level)` and handler (players
below the level do not see it) and can nest further literals. A node has either arguments or subcommands.
```java
commands.command("pets")
        .literal("tame", c -> c.executes(sender -> sender.reply("tamed")))                        // /pets tame
        .literal("rename", c -> c.argument("name", ArgType.WORD).executes(sender -> ...))         // /pets rename <name>
        .literal("mode", c -> c.argument("kind", ArgType.choice("follow", "stay")).executes(...)) // /pets mode follow|stay
        .literal("admin", c -> c.permission(2).literal("reset", r -> r.executes(...)))            // /pets admin reset
        .alias("pet")                                       // /pet = /pets
        .register();                                        // or .executes(handler) for a handler on the bare /pets
commands.alias("p", "pets");                                // another alias (the target can be any command)
```

Players, messages, teleport:
```java
events.onPlayerJoin(player -> {
    player.sendMessage("Welcome, " + player.name());          // chat line
    player.sendActionBar("arbor is here");                 // above the hotbar
    player.sendTitle("Hello", "subtitle, may be null");       // middle of the screen
    Location here = player.location();                        // dimension, x, y, z, yaw, pitch
    player.teleport(new Location(Location.NETHER, 8.5, 100, 8.5, 0, 0));  // across dimensions
    int level = player.permissionLevel();                     // 0-4, the game's own check
});
context.server().broadcast("to everyone");                    // also players(), player(name|uuid), blockAt(location)
```

Scheduler (server ticks, on the server thread):
```java
Scheduler.Task t = context.scheduler().runEvery(20, () -> log.info("every second"));
context.scheduler().runLater(100, t::cancel);                 // stop it after 5 seconds
```

Persistent data (side files next to the server, never in the world save; every change is saved at
once, atomically):
```java
DataStore server = context.serverData();                      // arbor-data/<mod>/server.properties
DataStore mine = context.playerData(player.uuid());           // arbor-data/<mod>/players/<uuid>.properties
mine.set("mark", "minecraft:overworld|8.5|-60|10.5|0|0");
String mark = mine.get("mark", "none");
DataStore claims = context.data("claims");                   // arbor-data/<mod>/claims.properties
claims.setAll(Map.of("next", "8", "claim.7", "overworld|3|-2"));  // one atomic save: all or nothing
for (UUID id : context.knownPlayers()) { /* every player with data for this mod, online or not */ }
```

HUD: `context.clientEvents().onHudText(hud -> hud.text("hello", 4, 4, 0xFFFFFF))` draws a line every
frame while the HUD is visible (below chat and the player list).

HUD anchors, panels and scale: `hud.anchoredLabel("PING 20", Anchor.TOP_RIGHT, 4, 4, 0xFFFF55, true, 1f, 0xA0000000, 2)`
draws text on a translucent panel pinned to a corner (offsets are margins from the edge; `CENTER` is
offset from the middle), `anchoredText`, `fill(x, y, w, h, color)`, `text(..., shadow, scale)`, `textWidth`
and `anchorX/anchorY` are there for custom layouts. All in GUI pixels, no game types.

The Mods screen: a **Mods (N)** button (top-left of the title screen and of the pause menu; a red **!** when a mod
did not load) opens a screen listing the client mods (name, version, id; `ArborMod.name()`/`version()` or the jar
manifest's version), the mods that were found but **not loaded** with the reason (missing dependency, needs a newer
Arbor, crashed in `onLoad`, ...), and, when connected to an Arbor server, the server's mods, with a **Configure**
button for every mod that called `events.registerConfigScreen(() -> ModScreen...)` and an **Open mods folder** button. `onJoinWorld` / `onLeaveWorld` fire when the client enters
or leaves a world or server, so a mod can reset its state.

A long list scrolls with the mouse wheel (Done stays in view), and a mod that has a config file but no screen of its
own gets a generated config screen: an edit box per property, Save writes `config/<id>.properties` and calls
`ArborMod.onConfigChanged(ModConfig)`. `ModScreen` has `field(...)`, `formButton(...)` and `footerButton(...)` for mods'
own screens.

![A long Mods screen, scrolled to the end](docs/media/client-mods-screen-scrolled.png)

![The generated config screen, edited](docs/media/client-auto-config-screen.png)

![The Mods screen opened from the pause menu](docs/media/client-mods-screen.png)

![HUD anchors: panels in the corners and a scaled label in the middle](docs/media/client-hud-anchors.png)

Keys, chat and screens (client):

```java
events.registerKey("open-menu", "Open the menu", "K", "My Mod", client ->
        client.openScreen(ModScreen.builder("My Mod")
                .line("Hello from a mod screen")
                .button("Say hi", c -> c.showMessage("hi"))
                .button("Close", Client::closeScreen)
                .build()));
```

The key is a real game key mapping: it is listed in Controls under "My Mod", can be rebound there, and the
binding is saved in options.txt. `showMessage` writes to the chat window, `showActionBar` above the hotbar.

`context.config()` reads `config/<mod id>.properties` (written with the defaults the mod asked for
when missing). `context.gameVersion()` is the detected game version. Built in: `/arbor` lists the
loaded mods; `/arbor report` (operators, console) saves a redacted support report zip, as does the Mods screen's
**Save a report** button. `/arbor reload <mod>` (level 3, console) re-reads that mod's config file, `/arbor settings`
(level 3, console) lists the shared settings and `/arbor fingerprint` prints the client mod set's code. The game's own
`/reload` re-adds mod commands but reloads no mod and no config file (docs/hooks.md). Keys that must match the
server can be declared shared (`config.declare(key, ConfigScope.SHARED)`): docs/config-scopes.md.

What a check run proves (excerpt of `./check.sh`, real 26.3 server, scripted client):
```
game version 26.3 -> hook table server-26.3
[arbor/hello-arbor] Hi there, ArborBot (permission level 0, at minecraft:overworld 2.5, -60.0, -9.5 (yaw 0, pitch 0))
[arbor/hello-arbor] ArborBot has no mark
[arbor/hello-arbor] mark of ArborBot set at minecraft:overworld 3.5, -60.0, -6.5 (yaw 0, pitch 0)
[arbor/hello-arbor] kept ArborBot from placing a block at 4, -60, -10 (y >= -60)
[arbor/hello-arbor] ArborBot places a block at 2, -61, -10
[arbor/hello-arbor] 40 ticks after join: sent message, action bar and title to ArborBot (online: 1)
[arbor/hello-arbor] took ArborBot back from minecraft:the_nether 8.5, 100.0, 8.5 (yaw 0, pitch 0) to minecraft:overworld 3.5, -60.0, -6.5 (yaw 0, p
[arbor/hello-arbor] server start #2 (from mod data)
[arbor/hello-arbor] mark of ArborBot is blocked (minecraft:stone), not teleported
bot: got title: arbor
bot: back at the saved spot at 3.5, -60.0, -6.5
```

## Tree theme

On the 26.3 client the main menu is dressed as a forest (panorama, wordmark, splashes, buttons, falling leaves); the
Mods screen has a "Tree theme: On/Off" button that restores the vanilla look at once. See [docs/theme.md](docs/theme.md).

![The themed title screen](docs/media/theme-title-on.png)

## Mods built on Arbor

Three server mods from the catalogue running together on one Arbor server, as seen in the real 26.3 client.
The Mods screen lists them next to the example mod:

![The Arbor Mods screen listing the server mods hello-arbor, kdr, mailboxes and economy](docs/media/gallery-mods-screen.png)

- [kdr](https://github.com/Arborworks/kdr) counts kills and deaths. `/kdr` prints the stats and
  `/kdrboard` shows a live sidebar.
- [mailboxes](https://github.com/Arborworks/mailboxes) keeps messages for players, online or not.
- [economy](https://github.com/Arborworks/economy) gives every player a coinpurse.

![The chat reply of the economy /balance command](docs/media/gallery-economy-balance.png)
*economy: `/balance` answers in chat.*

![Chat showing a new-message notice from another player](docs/media/gallery-mail-received.png)
*mailboxes: a join hook and a message hook tell the recipient about new mail.*

![Chat showing the result of /mail list](docs/media/gallery-mail-list.png)
*mailboxes: `/mail list` shows the stored messages.*

![The death screen with the kdr death message in chat](docs/media/gallery-kdr-death-screen.png)
*kdr: a death is counted as it happens.*

![The kdr stats line in chat](docs/media/gallery-kdr-stats.png)
*kdr: `/kdr` prints kills, deaths and the ratio.*

![The kdr sidebar on the right of the screen](docs/media/gallery-kdr-sidebar.png)
*kdr: `/kdrboard` turns on a server-driven sidebar.*

![The kdr top list floating in the world as a hologram: the title K/D leaderboard and five ranked lines on a dark panel, seen from a player standing four blocks away](docs/media/gallery-hologram-leaderboard.png)
*kdr: `/kdrholo set` floats the top list where an operator stands. It is a hologram, made of packets only (`Server.holograms()`): the world save holds nothing of it.*

![A form drawn by the game's own dialog screen: a title, a line of text, a name field, a Shout it checkbox, a Times slider, a Mood option button and Say hello and Cancel buttons](docs/media/gallery-dialog-form.png)
*A dialog form (`Player.showDialog`) on a client with no dialog code: the game's own screen, answered once and checked on the server.*

### Gallery: virtual blocks

![The bank screen opened by right-clicking the Coin Vault, a virtual block (a gold block plus an Arbor identity record), in front of the player](docs/media/gallery-virtual-block-vault.png)

*economy: right-clicking the Coin Vault opens the bank screen. The block is a plain gold block in the world; Arbor keeps its identity record beside the world (`scripts/run-test-vblocks.sh` proves removal, kill -9 and world copies). Taken with `scripts/client-steps-vault.sh` from the economy repository.*
![A windmill of block and item display entities standing in the world, its blades caught mid-turn, seen by an unmodified client](docs/media/gallery-display-model.png)
*example-mod: `/arbormodel` stands a windmill made of 14 display entities (`Server.models()`) and turns its blades with interpolated transforms. It is made of packets only: the world save holds nothing of it.*

### Gallery: more mods and the client UI

The Mods screen, now with the client mods (the minimap and the example mod) and the five server mods of this test server. The HUD shows the minimap with its coordinate panel in the top-left corner, the economy mod's balance sidebar on the right and the example mod's labels in the other corners:

![The Mods screen listing client mods Minimap and Hello Arbor, and on this server economy, hello-arbor, homes, kdr and mailboxes, with Configure buttons](docs/media/gallery-mods-screen-servermods.png)

![The HUD: the round minimap and its coordinate panel top left, the Coinpurse sidebar on the right, and the example mod's TOP RIGHT, BOTTOM LEFT and BOTTOM RIGHT labels](docs/media/gallery-hud-minimap-coords.png)

Screens and text from the other mods (each repo's README has more):

![The kdr leaderboard screen with eight example players ranked by K/D](docs/media/gallery-kdrtop-screen.png)
*kdr: `/kdrtop` opens a table screen.*

![The Homes screen with three homes, each with Go and Delete buttons](docs/media/ui-server-screen-rows-fit.png)
*homes: `/homes` lists the homes with Go and Delete.*

![The Mailbox screen with three new messages from AliceBot, each with Read and Delete](docs/media/gallery-mailbox-inbox.png)
*mailboxes: `/mail` opens the inbox.*

![The text map from /nations map with the legend "+ you # your nation . wilderness"](docs/media/gallery-nations-map.png)
*nations: `/nations map` prints the chunks around the player.*

![The title "Rivermark, Your nation" shown on entering claimed land](docs/media/gallery-nations-title.png)
*nations: a title shows the owner of the chunk the player walks into.*

![/pets list in the chat with two tamed pets, Bessie the cow and Truffle the pig, and the pig in front of the player](docs/media/gallery-pets-list.png)
*pets: `/pets list` shows the tamed mobs, their mode and which one is selected.*

![The minimap in the top-left corner at its default size](docs/media/gallery-minimap-corner.png)
*minimap: a client mod that draws a corner map from the loaded chunks.*

The screenshots are retaken with `scripts/client-steps-doc-shots-gallery.sh` (the header explains how).

## Install

For players and server owners (not developers): `./gradlew dist` builds `build/dist/arbor-<version>.zip`
with the agent, the example mods (`examples/`), `start-server.sh` / `start-server.bat`, a tool that
prints the exact JVM argument for the official launcher, `README-INSTALL.md` and the licence. It
is reproducible (fixed timestamps and order) and holds no game files. Steps for a dedicated server
and for the official Minecraft Launcher (a new installation with one JVM argument; deleting it removes
Arbor again), what Arbor writes (`config/`, `arbor-data/`) and why saves stay valid are in
[dist/README-INSTALL.md](dist/README-INSTALL.md).
**Back up `arbor-data/` (and `config/`) together with the world:** mod data lives next to `mods/`, not in the world folder, so restoring only the world leaves purses, claims and records out of step with it. The EULA is never accepted for you. Proven by `./check.sh`:
the zip is unpacked into a folder with a space in its name and its own start script runs the real server
(scripts/run-dist-server.sh); the real client harness uses the same `-javaagent` argument that
`dist/arbor-launcher-args.py` prints.

On Windows the Arbor desktop app opens the Arbor window first, and the launcher shows the Arbor installation with the tree icon
(screenshots from a real Windows 11 desktop):

![The Arbor window: banner, versions, client mods and Play](docs/media/arbor-window.png)

![The Arbor installation in the Minecraft Launcher, with the tree icon](docs/media/launcher-arbor-icon.png)

## Layout

| Folder | What |
|--------|------|
| `bridge/` | `ArborBridge`, the one class game code calls (goes on the bootstrap class path) |
| `api/` | What mods compile against, both sides: `ArborMod`, `ModContext`, `Events`, `ClientEvents`, `Commands`, `ModConfig`, `Scheduler`, `DataStore`, `Location`, facades |
| `agent/src` | Agent entry (side and version detection), mod loader, config, data, scheduler, commands, event bus, hook tables, game access (Java 21+) |
| `agent/src25` | `HookTransformer` (`java.lang.classfile`, Java 25) |
| `example-mod/` | `hello-arbor` (server): uses most server features: logs the events it listens to, `/hello [name]`, operator-only `/poke <player> [times]`, `/mark` + `/back` (per-player data, teleport across dimensions, refuses a blocked spot), keeps blocks at or below `protect-at-or-below-y`, refuses placements at or above `deny-place-at-or-above-y`, drops chat containing `blocked-word`, a start counter in server data, scheduled welcome message + action bar + title, a self-cancelling repeating task, and server reach (`deny-interact-block`, `deny-container-title`, a demo area with enter/leave, `/arborbar`, `/arborside`) |
| `example-client-mod/` | `hello-arbor-client`: logs client started, title screen, every 200 client ticks, stop; HUD text top-left plus anchored labels in the other corners and the middle, a config screen reachable from the Mods screen, join/leave log lines, a "UI demo" button on the title, pause and options screens; keys J (chat + action bar), K (a mod screen with text and buttons), G (asks the server for a ruby), U, I, Z and V (UI tree, widgets, images and canvas demos) and N (asks the server to flip the minimap policy) |
| `example-registry/` | `hello-registry`: a really registered item (experimental), needed on server and client |
| `examples/` | `getting-started` (the tutorial mod), `grove` and `strata-arcade` (larger example mods), `data-mod-hello` (a mod with no code), `wasm-assemblyscript` (a WebAssembly mod) |
| `wasm-host/` | `wasm-host`: the optional mod that runs `mods/*.wasm` in a sandbox ([docs/polyglot.md](docs/polyglot.md)) |
| `dist/` | What goes into the distribution zip: start scripts, the launcher-argument tools, the Windows desktop app, `README-INSTALL.md` |
| `mods/playtest-probe/` | `playtest-probe`: a [playtester](https://github.com/Preponderous-Software/playtester) probe (API only); off unless `-Darbor.playtest.out=DIR` |
| `tests/playtest/` | playtester profile (`profile.json`, `profile.md`) and `launch.sh` that starts the server with its own window and the bot |
| `tests/mods/` | six tiny test mods (a service provider and consumer, one that throws in `onLoad`, one that throws in a listener/command/task, one with a missing dependency, one that needs a newer Arbor); `check.sh` loads them next to `hello-arbor` in the real server run. Also `config-demo` and `filler-mods` (for the real-client Mods screen and settings checks) and `vblock-demo` (virtual blocks, `scripts/run-test-vblocks.sh`) |
| `test/src` | `ModRobustnessTest` (metadata, load order, rejected and failing mods, services; generates small mod jars from `test/mod-template`), `DispatchSmokeTest`: real loader + real mod jars, events fired through the bridge; scheduler, data store and version checks; `ReachChecks`: block interaction, containers, throttled moves and areas |
| `test/src25` | `TransformCheck`: real transformer on real game classes + JDK verifier (needs the jars) |
| `scripts/` | `run-test-server.sh` (several server runs on one fresh world), `test-server-lib.sh` (its server helpers, also sourced by mods in other repos), `join_bot.py` (scripted offline-mode client) |
| `docs/` | `hooks.md` (every hook and game name, how it was verified), `design-registries.md` (blocks and items: design, A0 items implemented), `registries-phase0.md` (phase 0 findings), `getting-started.md` (first mod), `versioning.md` (stability, releases) |

## Build and check

Gradle (wrapper included; run it on a JDK 25). No third-party dependencies, except the WebAssembly runtime
([Chicory](https://github.com/dylibso/chicory), Apache-2.0) bundled in the optional `wasm-host.jar`.

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew jars      # build/jars: agent, bridge, example mods, probe, wasm-host
JAVA_HOME=/path/to/jdk-25 ./gradlew check     # + smoke test (+ TransformCheck when the game jars are set)
JAVA_HOME=/path/to/jdk-25 ./check.sh          # everything below, pass or fail
```

`./check.sh` is the one gate. It needs the official game jars and a JDK 25 on the machine that runs it,
so on pull requests it is run by the maintainer's own runner and posted as the `localci` check
(`.github/workflows/check.yml`; on GitHub that job is skipped, so no hosted runner starts). Contributors
run it locally; see [CONTRIBUTING.md](CONTRIBUTING.md). It does: build (`-Xlint:all -Werror`), smoke test, TransformCheck on the
server and client jars, then a real server on a fresh flat world in a temporary folder, deleted
afterwards. Game files are read from `ARBOR_DL` (default `/root/scratch/arbor-dl`) or the
variables at the top of `check.sh`; they never go in this repo. The server only starts if the
EULA was accepted (see the top of `check.sh`).

The server part (`scripts/run-test-server.sh` with `ARBOR_JOIN_BOT=1`, 127.0.0.1:25591 by
default; `ARBOR_PORT` changes it) runs `scripts/join_bot.py`, a minimal offline-mode client, and
waits for every proof line:
1. **First run.** The bot joins (greeting with permission level and location), runs `/back` (nothing
   marked yet), `/mark`, chats, runs `/arbor`, `/hello`, `/hello Alex` and `/poke` (refused: not an
   operator), uses and breaks a block, has a chat message dropped and a protected block kept, gets
   the scheduled chat line, action bar and title, places one block and has one placement refused
   (the client gets air back). The console sends it to the Nether; the bot runs `/back` and is back
   in the Overworld. It leaves; the server stops.
2. **Second run, same world.** The server data counter says start #2. The bot is moved 20 blocks
   away and `/back` takes it back from the saved data; then the console puts stone where it
   stands and `/back` refuses ("is blocked"), changing nothing.

It switches the test server to `online-mode=false`, `white-list=false`, `gamemode=creative` and
`enforce-secure-profile=false`; the server is bound to 127.0.0.1 only and never announced.

By hand: put mod jars in `<server dir>/mods/` and start the server with
`java -javaagent:/path/to/arbor-agent.jar -jar server.jar nogui`
(`arbor-bridge.jar` must sit next to the agent jar). Stop it with `stop` from the console.

Client, by hand: in the launcher's installation settings, add the JVM argument
`-javaagent:<abs path>/arbor-agent.jar=<game dir>/mods` (bridge jar next to it) and put client
mod jars in `<game dir>/mods/`. The agent sees the client's main class on the class path and uses
the client hook table (`-Darbor.side=client|server` overrides). Lines go to `logs/latest.log`. To see HUD text, open a world (singleplayer is fine).

### The real client in the check

`scripts/run-test-client.sh` (part of `./check.sh` once the client files are fetched) starts a fresh
loopback test server, then the official, unmodified 26.3 client with the agent on a private Xvfb
display with Mesa's software OpenGL (llvmpipe, GL 4.5 core; `LIBGL_ALWAYS_SOFTWARE=1
GALLIUM_DRIVER=llvmpipe`, needed under WSL), as the offline dev user `ArborDev` (no Microsoft login;
offline-mode server on 127.0.0.1 only), straight into the server (`--quickPlayMultiplayer`). It waits
for: hook table `client-26.3`, `client started`, the server's join and greeting, `HUD text drawn`, and the
server mod's chat line arriving in the client (`[CHAT] Hi there, ArborDev! ...`), then screenshots the
window and stops everything by PID. `ARBOR_CLIENT_STEPS=<script>` runs extra steps in the world
(`client_key`, `client_shot`, `wait_client`, `wait_for`). `ARBOR_HELLO=0` leaves out the hello-arbor example mods (and their
proofs), so screenshots of your own mods show no example HUD text or chat.

The client needs Mojang's Linux native-library jars and the game assets. `python3 -I
scripts/fetch-client-files.py` downloads exactly what the version JSON and asset index list (Mojang
hosts only, sha1-checked) into `ARBOR_DL`, never into this repo. Expected, harmless log noise: 401 on
user properties and Realms (no login), no OpenAL device (no sound).

![The real 26.3 client with Arbor's HUD line, joined to the test server](docs/media/client-in-world.png)

Network round trip on the real client: the client mod pinged, the server mod's pong is on the HUD (green):

![Pong from the server mod on the client HUD](docs/media/client-network.png)

```java
// server mod
context.network().onMessageFromPlayer("hello/ping", (player, msg) ->
        context.network().sendToPlayer(player, "hello/pong", "pong for " + player.name()));
// client mod
context.network().onServerReady(mods -> context.network().sendToServer("hello/ping", "ping"));
context.network().onMessageFromServer("hello/pong", msg -> lastPong = msg.text());
```

## Playtester

`tests/playtest/` is a [playtester](https://github.com/Preponderous-Software/playtester) profile (x11
driver) that proves Arbor on a real 26.3 server, deterministically and without an AI:

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew -q jars
PT_ROOT=/tmp/pt pt smoke --game-dir .        # from this folder; PASS or FAIL, exit code 0 or 1
```

`launch.sh` builds a fresh server folder (mods `hello-arbor`, `playtest-probe`), starts the
official server jar (`MC_SERVER_JAR`, default `/root/scratch/arbor-dl/jar/server.jar`) with the
agent and **without `nogui`**, so the server opens its own Swing window on playtester's Xvfb display,
and joins `scripts/join_bot.py` as the player. Loopback only, offline mode, port 25591
(`ARBOR_PORT`; refused if in use). The EULA must be accepted (`ARBOR_EULA_FILE`).

The smoke script waits for the world, screenshots the window, lets the bot join and `/mark`,
types `give ArborBot minecraft:stone 4` and then `execute in minecraft:the_nether run tp ArborBot 8 100 8`
into the server window's console field, and passes when the probe records a `teleported` event from
the Nether back to the Overworld. So it proves, through the real window: the agent loads, the mods
run, a player joins, `/mark` and `/back` work across dimensions, and the probe's `state.json` and
`events.jsonl` match playtester's contract (`pt probe-check`).

![The server window with the bot joined](docs/media/playtest-server-window.png)

## Writing a mod

Implement `ArborMod`, list the class in `META-INF/services/dev.danielstephenson.arbor.api.ArborMod`,
compile against the `api` classes (`compileOnly(project(":api"))`, see `example-mod/build.gradle.kts`),
and drop the jar in `mods/`. See `example-mod/` (server), `example-client-mod/` (client). Events of the other side simply never fire, so one mod can do both.
Listeners, command handlers, scheduled tasks and network handlers that throw are logged once per
(mod, place) as `[arbor] mod X failed in <where>: <exception>` (again at the 10th, 100th ... failure) and
skipped; the game and the other mods keep running.

### Mod metadata, dependencies and services

Put an `arbor-mod.properties` in the jar (id, version, name, description, authors, `requires-arbor`,
`depends`, `optional-depends`; optional: a jar without one still loads). Mods load dependencies first, in
a stable order; a mod with a missing or too-old dependency, a too-new `requires-arbor`, a duplicate id or
a dependency cycle is skipped with one log line and everything else loads. Mods can read each other's
metadata (`context.modInfos()`) and offer services to dependents (`context.services().provide/lookup`).
See [docs/mod-metadata.md](docs/mod-metadata.md). Tiny test mods for all of this live in `tests/mods/`.

### Writing a mod

[docs/getting-started.md](docs/getting-started.md) takes you from an empty folder to a first mod (listener,
command, config, client part, a local test server); the code is `examples/getting-started`. What is stable
and what is experimental, how game versions map and how releases are cut: [docs/versioning.md](docs/versioning.md).

### Mods in other repos

A mod can live in its own repo and still build and test against this one (the `homes` mod in
`Arborworks/homes` does):
- Build: `settings.gradle.kts` has `includeBuild("../mc-arbor")` (any path to a checkout), and the mod
  uses `compileOnly("dev.danielstephenson.arbor:api")`; Gradle substitutes this build's `api`.
- Real server proof: its check script runs `./gradlew jars` here, sources `scripts/test-server-lib.sh`
  (`arbor_prepare_dir`, `start_server`, `wait_for`, `expect`, `stop_server`) and drives
  `scripts/join_bot.py`, whose `--set-cmd=NAME` / `--back-cmd=NAME` swap `/mark` and `/back` for the
  mod's own commands.

## Rules

- Never commit, copy or redistribute game code or a modified game jar. The jar is transformed in
  memory only, at load time.
- Running the server requires accepting the Minecraft EULA (https://aka.ms/MinecraftEULA).
- See [CLEANROOM.md](CLEANROOM.md).

## Licence

MIT, see [LICENSE](LICENSE). Minecraft is a trademark of Mojang/Microsoft; this project is not
affiliated with or endorsed by them.
