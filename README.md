# mc-lathe (working name)

A clean-room modding framework for Minecraft: Java Edition. A Java agent (`java.lang.instrument`)
loads mods from a `mods/` folder and injects a few event hooks into the official, unmodified
server or client jar as it loads, using the JDK's own class-file API. One agent jar and one mod
API serve both sides.

Status: early. Target **Minecraft 26.3** (unobfuscated, needs **Java 25**).
- Server: 9 events (2 of them cancellable), commands with arguments and permission levels, and
  per-mod config, all proven on a real 26.3 server.
- Client: 4 events and HUD text, proven offline against the real 26.3 client jar (transform +
  verifier, and dispatch); not yet launched for real (needs a desktop with a display, see below).

| Side | Events (`context.events()` / `context.clientEvents()`) |
|------|--------|
| Server | `onServerStarted`, `onTick`, `onPlayerJoin`, `onServerStopping`, `onBlockUse`, `onBlockBreak`, `onChat`; cancellable: `onBeforeBlockBreak`, `onBeforeChat` |
| Client | `onClientStarted`, `onTitleScreen`, `onClientTick`, `onClientStopping`, `onHudText` |

Cancelling (`event.cancel()`) makes the game take its own refusal path: a kept block is resent to
the client, a dropped chat message reaches nobody (docs/hooks.md has the bytecode details). If
anything goes wrong inside mc-lathe, nothing is cancelled.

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
game reports "No player was found" itself). Permission levels are the game's operator levels 0-4;
players below the level do not even see the command.

HUD: `context.clientEvents().onHudText(hud -> hud.text("hello", 4, 4, 0xFFFFFF))` draws a line every
frame while the HUD is visible (below chat and the player list).

`context.config()` reads `config/<mod id>.properties` (written with the defaults the mod asked for
when missing). Built in: `/lathe` lists the loaded mods.

## Layout

| Folder | What |
|--------|------|
| `bridge/` | `LatheBridge`, the one class game code calls (goes on the bootstrap class path) |
| `api/` | What mods compile against, both sides: `LatheMod`, `ModContext`, `Events`, `ClientEvents`, `Commands`, `ModConfig`, facades |
| `agent/src` | Agent entry (side detection), mod loader, config, commands, event bus, hook tables (Java 21+) |
| `agent/src25` | `HookTransformer` (`java.lang.classfile`, Java 25) |
| `example-mod/` | `hello-lathe` (server): logs every server event, `/hello [name]`, operator-only `/poke <player> [times]`, keeps blocks at or below `protect-at-or-below-y` (default -64), drops chat containing `blocked-word` (default `forbidden`), config file |
| `example-client-mod/` | `hello-lathe-client`: logs client started, title screen, every 200 client ticks, stop; HUD text top-left |
| `test/src` | `DispatchSmokeTest`: real loader + both real mod jars, events fired through the bridge |
| `test/src25` | `TransformCheck`: real transformer on real game classes + JDK verifier (optional, needs the jars) |
| `docs/hooks.md` | Each hook, where it is, and how the names were verified |

## Build and run

```sh
JAVA_HOME=/path/to/jdk-25 ./build.sh                  # jars in build/jars, runs the smoke test
JAVA_HOME=/path/to/jdk-25 MC_SERVER_INNER_JAR=... MC_CLIENT_JAR=... MC_CLIENT_LIBS="..." ./build.sh
                                                      # + TransformCheck on the real game jars
JAVA_HOME=/path/to/jdk-25 MC_SERVER_JAR=/path/to/server.jar MC_LATHE_JOIN_BOT=1 \
  scripts/run-test-server.sh   # 127.0.0.1:25591; console `lathe`; bot joins and acts; waits for every event line
```

`MC_LATHE_JOIN_BOT=1` runs `scripts/join_bot.py --act`, a minimal offline-mode client, so the
player events can be tested without a game client: it joins, chats, runs `/lathe`, `/hello`,
`/hello Alex` and `/poke` (refused: the bot is not an operator), uses the block under it and breaks
it, then sends a chat message the example mod drops and tries to break the protected block below
(the script checks the server resent that block). The console runs `lathe` and `poke LatheBot 3`.
Bot mode expects a fresh flat world: delete `<server dir>/world` between runs. It switches the test server to `online-mode=false`,
`white-list=false` (26.3 defaults to `white-list=true`), `gamemode=creative` and
`enforce-secure-profile=false`; the server is bound to 127.0.0.1 only.

By hand: put mod jars in `<server dir>/mods/` and start the server with
`java -javaagent:/path/to/mc-lathe-agent.jar -jar server.jar nogui`
(`mc-lathe-bridge.jar` must sit next to the agent jar).

Client (not yet tried for real): in the launcher's installation settings, add the JVM argument
`-javaagent:<abs path>/mc-lathe-agent.jar=<game dir>/mods` (bridge jar next to it) and put client
mod jars in `<game dir>/mods/`. The agent sees the client's main class on the class path and uses
the client hook table (`-Dmclathe.side=client|server` overrides). Lines go to `logs/latest.log`. To see HUD text, open a world (singleplayer is fine).

## Writing a mod

Implement `LatheMod`, list the class in `META-INF/services/dev.danielstephenson.mclathe.api.LatheMod`,
compile against the `api` classes, and drop the jar in `mods/`. See `example-mod/` (server) and
`example-client-mod/` (client). Events of the other side simply never fire, so one mod can do both.
Listeners and command handlers that throw are logged and skipped; the game keeps running.

## Rules

- Never commit, copy or redistribute game code or a modified game jar. The jar is transformed in
  memory only, at load time.
- Running the server requires accepting the Minecraft EULA (https://aka.ms/MinecraftEULA).
- See [CLEANROOM.md](CLEANROOM.md).

## Licence

MIT, see [LICENSE](LICENSE). Minecraft is a trademark of Mojang/Microsoft; this project is not
affiliated with or endorsed by them.
