# Your first Arbor mod

From an empty folder to a mod that greets players, has a command, a config file and a client part, tested on
a local server. About twenty minutes. You need a JDK (21 or newer; Arbor itself and Minecraft 26.3 run on
Java 25) and the official Minecraft 26.3 server jar from minecraft.net.

Every code block below that names a `file=` is checked against the real file in
[`examples/getting-started/`](../examples/getting-started), which the repository's build compiles on every
check, so this page cannot drift from the code. Stable and experimental parts of the API are listed in
[versioning.md](versioning.md).

## 1. Set up the project

Take the [template repository](https://github.com/Arborworks/arbor-mod-template) (or make the files below by
hand). The layout:

```
greeter/
  build.gradle.kts
  settings.gradle.kts
  src/example/greeter/GreeterMod.java
  resources/arbor-mod.properties
  resources/META-INF/services/dev.danielstephenson.arbor.api.ArborMod
```

`settings.gradle.kts`:

```kotlin file=examples/getting-started/standalone/settings.gradle.kts
rootProject.name = "greeter"
```

`build.gradle.kts` compiles against the **api jar of an Arbor release**. The build downloads it once and
refuses it if its sha256 differs from the one you pinned. Open the release page of the Arbor version you
want, copy the line for `arbor-api-<version>.jar` from `SHA256SUMS`, and put the version and the hash at the top
(below they are those of 0.3.0, the first release with a published api jar):

```kotlin file=examples/getting-started/standalone/build.gradle.kts
import java.net.URI
import java.security.MessageDigest

// A standalone Arbor mod build: compiles against the api jar of an Arbor release, downloaded once and
// checked against a pinned sha256. No Arbor checkout, no game files.
plugins { java }

// Take the version and the sha256 from the release page (the SHA256SUMS file lists arbor-api-<version>.jar).
val arborVersion = "0.3.0"
val arborApiSha256 = "0ad4c42624c3e3ad126896e9bf17da1ca4c6f879e20469cd4f1eba63cd1f35b1"
```

The rest of that file (the download task, `compileOnly`, `--release 21` with `-Xlint:all -Werror`) is in the
template and in the repository; you only edit those two values. Use a Gradle wrapper (`gradle wrapper` once, or
copy `gradlew` and `gradle/` from the template). The API is `compileOnly`: the agent provides it at run time, so
your jar must not contain it.

Mods never need game files to build. Arbor's API has no Minecraft types in it.

## 2. Describe the mod

`resources/arbor-mod.properties` is read before any of your code runs:

```properties file=examples/getting-started/resources/arbor-mod.properties
id=greeter
version=1.0.0
name=Greeter
description=Tutorial mod: greets players, /greet, a config file, a client HUD line.
authors=Arbor contributors
requires-arbor=0.3.0
```

`id` must equal what `ArborMod.id()` returns. `requires-arbor` is the lowest Arbor version that has every API
you call; an older Arbor skips the mod with one log line. Dependencies on other mods go in `depends` (see
[mod-metadata.md](mod-metadata.md)).

Arbor finds the entry point with Java's `ServiceLoader`, so the jar needs one more file,
`resources/META-INF/services/dev.danielstephenson.arbor.api.ArborMod`, containing the class name:

```text file=examples/getting-started/resources/META-INF/services/dev.danielstephenson.arbor.api.ArborMod
example.greeter.GreeterMod
```

## 3. The mod class

```java file=examples/getting-started/src/example/greeter/GreeterMod.java
public final class GreeterMod implements ArborMod {
    @Override
    public String id() {
        return "greeter";
    }

    @Override
    public void onLoad(ModContext context) {
        String greeting = context.config().get("greeting", "Welcome");
        context.logger().info("loaded on the " + context.side() + " (greeting \"" + greeting + "\")");
```

`onLoad` runs once, before the game starts; register everything there. `ModContext` is your handle to
everything: `events()`, `clientEvents()`, `commands()`, `config()`, `scheduler()`, `network()`, `logger()`,
`serverData()` and more. If the same jar is installed on a server and on a client, `side()` says which game
loaded it, so one jar can have both parts, as this one does.

### A config file

`context.config().get("greeting", "Welcome")` reads `config/greeter.properties` in the server (or game)
folder. The first start writes that file with every key you asked for and its default, so a server owner can
edit it; `getInt` and `getBoolean` do the same for numbers and flags. A value that does not parse is logged and
the default is used.

### A listener

```java file=examples/getting-started/src/example/greeter/GreeterMod.java
        if (context.side() == Side.SERVER) {
            // A listener: runs for every player who joins.
            context.events().onPlayerJoin(player -> player.sendMessage(greeting + ", " + player.name() + "!"));
```

`Events` has a listener method per event (`onBlockBreak`, `onChat`, `onPlayerDeath`, ...). The `onBefore...`
ones get an event you can `cancel()`. If your listener throws, Arbor logs `mod greeter failed in <event>` and
carries on; the game and other mods are not affected.

### A command

```java file=examples/getting-started/src/example/greeter/GreeterMod.java
            context.commands().command("greet").optionalArgument("name", ArgType.WORD).executes(sender -> {
                String who = sender.args().has("name") ? sender.args().string("name") : sender.name();
                sender.reply(greeting + ", " + who + "!");
            });
```

Argument types (`WORD`, `TEXT`, `INTEGER`, `PLAYER`) are types the vanilla client already knows, so tab
completion works with an unmodified client (`ArgType.choice("a", "b")` is a word from a fixed set, tab-completed; `.literal("name", c -> ...)` adds subcommands and `.alias("other")` a second name, see the README). `.permission(2)` restricts a command to game masters; players below
the level do not see it.

### The client part

```java file=examples/getting-started/src/example/greeter/GreeterMod.java
            // Client part: one line of text on the HUD, and a chat line when you join a world.
            context.clientEvents().onHudText(hud -> hud.text("Greeter is loaded", 4, 4, 0xFFFFFF));
            context.clientEvents().onJoinWorld(client -> client.showMessage(greeting + " from the Greeter client mod"));
```

A client mod is a jar in the client's `mods/` folder with the same structure. `ClientEvents` has the client's
events, key bindings (`registerKey`, listed in the game's Controls screen), and `Client.openScreen(ModScreen)`
for simple screens. A client mod can talk to a server mod with `context.network()` when both run Arbor; a
vanilla server or client just ignores it. The Mods button on the title screen lists every loaded mod and gives
a mod with a config file an edit screen for free.

Look at [`example-mod`](../example-mod) and [`example-client-mod`](../example-client-mod) for more: virtual
items, per-player data, protection rules, key bindings, HUD anchors and screens.

## 4. Build

```
./gradlew jar
```

`build/libs/greeter.jar` is the mod. If it says the hash differs, the file you downloaded is not the release you pinned.

## 5. Test on a local server

1. Download the install bundle `arbor-<version>.zip` from the same release and unzip it into an empty folder
   `server/`. Put the official 26.3 `server.jar` next to `start-server.sh` (see `README-INSTALL.md` in the
   bundle for the details, Windows included).
2. Copy `greeter.jar` into `server/mods/`.
3. `./start-server.sh`. The first start writes `eula.txt` and stops: accepting the
   [Minecraft EULA](https://aka.ms/MinecraftEULA) is your decision, edit the file yourself and start again.
4. In the log: `[arbor] mod greeter ...` and `[arbor] 1 mod(s) loaded`. Type `arbor` in the console to list
   mods at any time. `config/greeter.properties` now exists; change `greeting`, restart, and the message changes.
5. Join with an unmodified 26.3 client (`localhost`): the chat shows your greeting; `/greet` and `/greet Alex`
   answer. In the console, `greet` works too.

For the client part, start the official launcher with the `-javaagent` argument printed by
`arbor-launcher-args.py` (or `.ps1`) from the bundle, put `greeter.jar` in the game folder's `mods/`, and join
the world: the HUD line appears top left and the chat shows the greeting.

![Chat after joining: the client mod's line, the server mod's greeting, and the example mod's greeting; "Greeter is loaded" on the HUD, top left](media/guide-greeter-chat.png)

`/greet Alex` answers in chat with the greeting and the name:

![The reply to /greet Alex in the chat](media/guide-greet-command.png)

The Mods button (title screen and pause menu) lists the mod with the `id`, `version` and `name` from
`arbor-mod.properties`, under "Client mods" and, on an Arbor server, "Server mods"; a mod with a config file also
gets a Configure button:

![The Mods screen listing greeter v1.0.0 as client mod and server mod](media/guide-mods-screen-greeter.png)

If a mod does not load, the log says why in one line: a missing dependency, a too-new `requires-arbor`, an `id`
that does not match `ArborMod.id()`, a duplicate id.

## 6. Ship it

Give the jar to server owners (put it in a release of your own repository). Bump `version` in
`arbor-mod.properties` for each release. Keep `requires-arbor` at the lowest Arbor version that has what you
use, and read the CHANGELOG of each Arbor release; only the `api` module is covered by the stability promise.
