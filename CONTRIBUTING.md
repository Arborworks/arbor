# Contributing to Arbor

Thanks for helping. A few rules keep Arbor clean and keep worlds safe.

## Clean room

- Game names come only from `javap` on the official jars. Each new name gets a row in `CLEANROOM.md` that says how it was found.
- Never commit, copy or modify game files. That covers jars, classes, assets, textures, sounds, and decompiled or remapped sources.
- Don't use code or documentation from other mod loaders.

## Running the check

`./check.sh` is the gate for every change. It builds everything, runs the offline tests, then runs a real 26.3 server (and, when a display is available, the real client) against the official jars.

1. Install a JDK 25 and set `JAVA_HOME`.
2. Download the official 26.3 server and client files yourself. `scripts/fetch-client-files.py` fetches the client files from Mojang. Then point `ARBOR_DL` (or `MC_SERVER_JAR` and the other variables at the top of `check.sh`) at them. The defaults are the maintainer's paths.
3. Read the Minecraft EULA. If you accept it, put `eula=true` in a file and set `ARBOR_EULA_FILE` to that file. Arbor never accepts the EULA for you.
4. Run `JAVA_HOME=/path/to/jdk-25 ./check.sh`. `ARBOR_SKIP_SERVER=1` runs only the offline part.

On pull requests, GitHub runs no hosted CI. The maintainer runs `./check.sh` on their own machine and posts the result as the `localci` check.

## Save safety

Anything that writes new data into a world must show that the world still loads on the plain game after the mod is removed (see the vanilla run in `scripts/run-test-server.sh`), or say clearly that it does not.

## Pull requests

Keep each change focused, add a proof line to `check.sh` for new behaviour, and add a `CHANGELOG.md` entry under `## Unreleased`. Code is MIT-licensed (see `LICENSE`).
