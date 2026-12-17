# Installing Arbor

Arbor loads mods into the official, unmodified Minecraft: Java Edition **26.3** server and client.
It is a Java agent: you add one argument to how the game starts. It does not change or replace any
game file. Needs **Java 25** (Minecraft 26.x itself needs it; the launcher brings its own).

What is in this folder:

| File | What it is |
| --- | --- |
| `arbor-agent.jar`, `arbor-bridge.jar` | Arbor. Keep them together in one folder. |
| `start-server.sh`, `start-server.bat` | Start a dedicated server with Arbor (Linux/macOS, Windows). |
| `arbor-app.ps1`, `arbor.ico`, `arbor.png` | The Arbor desktop app for Windows (section B): a clickable Arbor icon. |
| `arbor_splash_banner.png`, `arbor_splash_bg.png`, `ART-LICENSE.txt`, `VERSION.txt` | Art (CC0) and version text for the Arbor window the app shows. |
| `arbor-launcher-args.ps1`, `arbor-launcher-args.py` | Print the exact text to paste into the official launcher (section C, by hand). |
| `examples/` | Optional example mods: `hello-arbor.jar` (server), `hello-arbor-client.jar` (client), `playtest-probe.jar` (developer tool, skip it). |
| `mods/` | Server mods go here. |
| `LICENSE`, `README-INSTALL.md` | MIT licence, this file. |

Arbor never contains, downloads or modifies game files. You get the game from Mojang.

## A. A dedicated server

1. Put the files of this folder (all of them, or at least `arbor-agent.jar`, `arbor-bridge.jar` and
   your start script) in your server folder, next to the official `server.jar` for 26.3
   (from minecraft.net). Install Java 25 (for example from https://adoptium.net).
2. Put mod jars in `mods/`. To try Arbor: copy `examples/hello-arbor.jar` into `mods/`.
3. Start it: `./start-server.sh` (Linux/macOS: `chmod +x start-server.sh` once if needed) or double-click
   `start-server.bat` (Windows). If Java is older than 25 the script says so and stops.
4. **The Minecraft EULA is yours to accept.** The first start writes `eula.txt` and stops. Read
   https://aka.ms/MinecraftEULA, change `eula=false` to `eula=true` yourself, and start again. The
   scripts never do this for you.
5. In the server log look for `[arbor] 1 mod(s) loaded`. Type `arbor` in the console: it prints
   `arbor: 1 mod(s) loaded: hello-arbor` (the list of mods) at any time. Stop with `stop` in the console.

Options (environment variables): `ARBOR_MEMORY` (default `2G`), `JAVA_HOME`, `MC_SERVER_JAR`,
`ARBOR_MODS_DIR`. Extra arguments are passed to the game (`./start-server.sh --port 25570`).

If you already have your own start command, add this one argument before `-jar`:

    -javaagent:/full/path/arbor-agent.jar=/full/path/to/mods

(The part after `=` is the mods folder. Paths with spaces work in a script or a shell when the whole
argument is in double quotes.)

## B. The Arbor desktop app (Windows, easiest)

An **Arbor** icon on your desktop and in the Start menu. Clicking it opens the official Minecraft
Launcher with the installation **Arbor (Minecraft 26.3)** already selected; press **Play**. It uses your
normal launcher and Microsoft login, and your other installations and worlds are left alone.

![The Arbor window](https://raw.githubusercontent.com/Arborworks/arbor/main/docs/media/arbor-window.png)

1. Unzip this distribution anywhere. In PowerShell, in that folder, run once:

        powershell -ExecutionPolicy Bypass -File .\arbor-app.ps1 -Install

   It copies Arbor to `%LOCALAPPDATA%\Arbor`, adds the two shortcuts, and opens the launcher.
2. Client mods go in `%LOCALAPPDATA%\Arbor\client-game\mods` (that installation's own game folder:
   fresh settings, no worlds of your own).
3. Each click of the icon opens the **Arbor window**: the banner, the Arbor and Minecraft versions, the client mods
   found in the mods folder (name and version from each jar's `arbor-mod.properties`, else the file name), and
   a big **Play** button (Enter). Play does 3b below, opens the launcher, then closes the window. **Open mods folder**
   opens the folder in Explorer; **Close** (Esc) leaves without doing anything. To skip the window, add `-NoSplash`
   to the shortcut's command line (or to a script's call); if the window cannot be built, the app skips it by itself.
   The Arbor installation in the launcher shows the Arbor tree as its icon.
3b. Play adds or refreshes the launcher installation and marks it as the last used one.
   The launcher rewrites its installation list while it is open, so the first time (or after an
   Arbor update moves things) the app asks you to close the launcher and click again. Before the first
   change it saves `launcher_profiles.json.before-arbor` next to the launcher's file, and
   `launcher_profiles.json.arbor-backup` before every later one.
4. Before the app's first run, open the Minecraft Launcher once and sign in: the app needs the
   launcher's `launcher_profiles.json` to exist. The first **Play** downloads Minecraft 26.3 and its
   Java runtime, so it needs internet and takes a few minutes.
5. Because the game folder is fresh, the first start shows Minecraft's **Welcome / Narrator** screen;
   press **Continue**. The title screen then has a **Mods (n)** button: that is Arbor running.

**Safety.** Before the app changes the launcher's installation list, replaces one of its own files, or installs, it copies
what is about to change into `%LOCALAPPDATA%\Arbor\backups\<date-time>\` (`launcher_profiles.json`, replaced files
under `app\`, your client mods under `mods\`; the newest five sets are kept). If a change fails, the old file is put
back by itself. `install-record.json` lists every file the app wrote (with its sha256) and the shortcuts; the uninstall
removes only those and never deletes a mod or a world. To go back to the installation list from before the last
change, close the launcher and run
`powershell -ExecutionPolicy Bypass -File "$env:LOCALAPPDATA\Arbor\arbor-app.ps1" -RestoreBackup`
(the list as it is now is saved as `launcher_profiles.json.before-restore`).

```
%LOCALAPPDATA%\Arbor\
  install-record.json
  backups\20261213-150354-581\launcher_profiles.json
                              app\arbor-agent.jar        (the file the install replaced)
                              mods\my-mod.jar            (a copy; the original stays)
```

**Check a fresh install without touching your own setup.** `arbor-app.ps1 -FreshMachineTest` runs the install and
uninstall as a stranger's first run would, inside a temporary sandbox folder (never your launcher, your Arbor folder or
your desktop), and prints one line per check. It covers a clean machine, a launcher with many other installations, a mods
folder with hundreds of files, and a launcher that was never opened (that case must give the plain "open the Minecraft
Launcher once" message). Exit code 0 means every check passed, 5 means something failed.

```
== state: clean
PASS  install finished without an error
PASS  every recorded file matches its sha256
PASS  launcher has the Arbor installation for 26.3
PASS  its JVM arguments carry the agent, quoted because the path has spaces
PASS  a second install changes nothing it should not (no error, still one Arbor installation)
PASS  uninstall kept the Arbor folder and the mods
== state: no-launcher
PASS  install says to open the launcher first (plain words)
FRESH MACHINE TEST: all checks passed
```

**Remove it:** close the launcher, then run
`powershell -ExecutionPolicy Bypass -File "$env:LOCALAPPDATA\Arbor\arbor-app.ps1" -Uninstall`. It deletes the
launcher installation and the shortcuts and keeps the `%LOCALAPPDATA%\Arbor` folder (worlds and mod data
of that installation) for you to delete when you are sure.

## C. The official Minecraft Launcher, by hand (Windows, also macOS/Linux)

Do this once. It makes a separate installation, so your normal Minecraft is not touched.

1. Unzip this distribution to a folder **without spaces**, for example `C:\Arbor` (spaces work, but
   the launcher's argument box is fussy about them). Keep `arbor-agent.jar` and `arbor-bridge.jar` together.
2. Run the tool that prints your exact argument. In PowerShell, in that folder:

        powershell -ExecutionPolicy Bypass -File .\arbor-launcher-args.ps1

   (or `python arbor-launcher-args.py C:\Arbor`). It prints one line like

        -javaagent:C:\Arbor\arbor-agent.jar=C:\Arbor\client-game\mods

   Copy that line. It also tells you the mods folder. Create that folder
   (`C:\Arbor\client-game\mods`) and put **client** mod jars in it, for example
   `examples\hello-arbor-client.jar`.
3. Open the Minecraft Launcher, go to **Installations**, **New installation**:
   - **Name:** `Minecraft 26.3 + Arbor`
   - **Version:** `release 26.3` (turn on *Snapshots* only if it is not listed; Arbor only hooks the
     game versions it knows, 26.3 today. Any other version just runs plain Minecraft, and the log
     says `UNSUPPORTED game version`.)
   - **Game directory:** *More options*, then `C:\Arbor\client-game` (the folder the tool printed
     with `mods` inside it; a new game directory means fresh settings and no worlds of your own, which
     is the safe way to try it. To use your normal worlds instead, run the tool with
     `-GameDir "$env:APPDATA\.minecraft"` and use the line it prints; Arbor then keeps its own files
     in `.minecraft\config` and `.minecraft\arbor-data`.)
   - **Java executable:** leave it unticked. For 26.3 the launcher downloads the Java 25 runtime on its
     own. Only if you ticked it earlier, point it at a Java 25 `javaw.exe`.
   - **JVM arguments:** *More options*; **add** the line from step 2 at the end of the existing
     text, separated by one space (do not delete the other arguments).
4. **Create**, then **Play** that installation. In game, the title screen and the pause menu have a
   **Mods** button. In `logs\latest.log` of the game directory Arbor's lines start with
   `[arbor] hooked` (for example `[arbor] hooked title_screen`). The `arbor agent starting` and
   `N mod(s) loaded` lines go to the game's standard output, which the launcher only shows if its
   *Open output log when the game starts* setting is on.

**Remove Arbor again:** in the launcher's Installations list, delete the `Minecraft 26.3 + Arbor`
installation (or just delete the `-javaagent:...` text from its JVM arguments). That returns the
game to plain vanilla. Then delete the Arbor folder if you like.

Servers with Arbor mods are joinable by a plain, unmodified client: vanilla players are never sent
anything they cannot handle. Client mods that talk to a server mod need Arbor on both sides.

## Reporting a problem

Click **Save a report** on the Mods screen (or, on a server, run `arbor report` in the console or as an operator). It writes
`arbor-reports/arbor-report-<time>.zip` in the game folder. Attach that file to your bug report.

![The Mods screen with the Save a report button](../docs/media/mods-screen-save-report.png)

![The chat line after saving](../docs/media/report-saved-chat.png)

- Inside: the end of the game log, up to three crash reports, the mod list (versions, jar hashes, a short mod-set code), the
  mods' config files and `manifest.txt`, which lists what is in the report and what was left out.
- Removed before anything is written: your Windows/Linux user name (in paths and on its own), player names (shown as
  `<player-1>`), IP addresses (`<ip>`, `<lan-ip>`; `127.0.0.1` stays), tokens, passwords and e-mail addresses, UUIDs.
- Never read: worlds, saves, backups, and the mods' saved data (`arbor-data`). `config/arbor-permissions.properties` is
  left out because it names players. JVM arguments and environment variables are not collected.
- Open the zip and read it before you send it. The redactor is careful, but you know what is private to you.

## What Arbor writes, and save safety

- **Next to the `mods` folder** (the server folder, or the installation's game directory):
  `config/<mod>.properties` (mod settings; files you may edit) and `arbor-data/<mod>/...`
  (a mod's own saved data, for example `arbor-data/homes/players/<uuid>.properties`). Plain text.
  Nothing is written into the game's jars or into a `world/` folder by Arbor itself.
- **Your worlds stay valid without Arbor.** Mod items are ordinary vanilla items (a stand-in such as
  an emerald, with a name, lore and item components), so a world or inventory that has them still
  loads in plain Minecraft with the mod removed. This is tested: the check starts the same world
  again on the unmodified game after a run with mods and requires that it loads (design:
  `docs/design-registries.md`, proof: `docs/registries-phase0.md` in the repository).
  What goes away with the mod: its commands, its custom behaviour, and the data in `arbor-data/`
  (kept on disk, unused, until you delete it).
- **Arbor tells you when a world's mod set changed.** For each world it keeps a small record of the mod jars (name and
  sha256) the world last ran with, in `arbor-data/world-mod-sets/` (not in the world folder, so the world stays plain
  vanilla data). Start the server or open the single-player world with other mods and the log says
  `WARNING: World "world" last ran with a different mod set: 1 added (...), 1 removed (...), 1 changed (...)`;
  operators see it in chat when they join, a single-player player gets a chat line and a toast. It only warns: nothing is
  changed or deleted. The first run just records.

  ![The warning in a single-player world's chat](../docs/media/world-modset-warning.png)

- Back up your world before trying any mod, anyway. A mod is code from someone else.
- Back up `arbor-data/` (and `config/`) together with the world. The mods' data lives next to `mods/`, not inside the world folder, so restoring only a world backup leaves purses, claims and records out of step with the world.
- Removing Arbor: take away the `-javaagent:` argument (server: use your usual start command, not the
  script; launcher: delete the installation or the argument). Nothing else needs undoing.

## If it does not work

- The log has no `arbor` lines: the JVM argument is not being used. Check the path, that
  `arbor-bridge.jar` is next to `arbor-agent.jar`, and that the whole argument is one piece.
- `UNSUPPORTED game version`: Arbor does not know that Minecraft version yet; the game runs plain.
- A mod does not load: the log says why in one line (`mod X not loaded: ...`). Other mods still load.
- The game says the Java version is wrong: use the launcher's own runtime (do not set a Java
  executable), or on a server install Java 25.
