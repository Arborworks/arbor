# Versioning, stability and releases

Arbor has one version number, `MAJOR.MINOR.PATCH`, written once per release as a tag `vX.Y.Z`. It is the
same number in `build.gradle.kts`, in `Versions.ARBOR` (the agent, what `requires-arbor` in a mod's
`arbor-mod.properties` is compared with) and in the CHANGELOG heading. `scripts/check-release-version.sh`
checks that all three agree before a release is built.

## What is stable: the `api` module

The classes in the `api` module (package `dev.danielstephenson.arbor.api`) are the public contract for mods.
They follow [semantic versioning](https://semver.org):

- **Patch** (0.3.0 to 0.3.1): fixes only. A mod built against 0.3.0 runs unchanged.
- **Minor** (0.3.x to 0.4.0): additions only: new interfaces, new methods (as `default` methods on interfaces
  that mods implement, such as `ArborMod`), new events, new enum constants where a mod does not switch over
  the enum exhaustively. A mod built against an older minor keeps loading and running.
- **Major**: may remove or change API. Until 1.0.0, a **minor** release may also remove or change an API
  that is marked deprecated for at least one release; the CHANGELOG says so under the heading "Breaking".
  Arbor is 0.x: expect that to happen rarely and never silently.

Mods are not recompiled by Arbor, so a compiled mod keeps working across patch and minor releases. The agent
refuses (with one log line, the other mods still load) a mod whose `requires-arbor` is newer than the agent;
it does not check anything else about the API a jar was built against. So a mod author sets `requires-arbor` to the lowest version that has every API the
mod calls, and keeps compiling against that version's api jar.

The API never has a Minecraft type in a signature. A mod that goes beyond it (the `handle()` objects, or
reflection into game classes) is on its own for game updates; that is not covered by this policy.

## What is experimental

Labelled "experimental" in the CHANGELOG and the Javadoc, and allowed to change in any minor release without
a deprecation period:

- **Registries and virtual content**: virtual items (`Content`, `ItemSpec`, `ItemHandle`), and the planned
  virtual blocks and registry work ([design-registries.md](design-registries.md)). The save format of
  anything a mod writes into a world through these is part of what is being proven; read the CHANGELOG
  before upgrading a server that uses them.
- **`@Experimental` API**: types and methods annotated `dev.danielstephenson.arbor.api.Experimental` (since 0.8.0:
  `Content.registerItem`, `registeredItemIds`, `registerBlock`, `registeredBlockIds`, `BlockSpec`, `BlockHandle`) are
  **outside the 1.0 freeze**: not covered by semantic versioning, they may change or go away in any release. The annotation
  has runtime retention and `docs/api-schema.json` carries `"experimental": true` on them, so tools can tell.
- Anything the CHANGELOG introduces with the word "experimental".

Everything outside the `api` module is **internal** and may change in any release: the agent, the bridge, the
hook table, the launcher scripts' internals. Their command-line surface (`start-server.sh`, the
`-javaagent:` argument, the `mods/` and `config/` folders, the file names in a release) is stable like the API.

## Game versions

Arbor targets one Minecraft version at a time. The agent reads the game's version at start and hooks only
versions it has a table for; on any other version it installs no hooks and logs one loud line, instead of guessing.

| Arbor | Minecraft |
|-------|-----------|
| 0.1.0 and later (all current) | **26.3** (Java 25) |

Nothing else is supported. A new game version gets its own hook table (`docs/hooks.md`, verified with `javap`
on the official jars) and the next table is announced in the CHANGELOG. When the table for a new game version
arrives, the table for the old one stays until the CHANGELOG says it is dropped.

## Release assets

Every release (a GitHub release created by `.github/workflows/release.yml` when a `v*` tag is pushed) has:

| File | What |
|------|------|
| `arbor-<version>.zip` | The install bundle for players and server owners (README-INSTALL.md inside). |
| `arbor-agent.jar`, `arbor-bridge.jar` | The agent and its bridge, under fixed names. The agent finds the bridge in its own folder, so keep the two together. A host that downloads Arbor pins these by sha256. |
| `arbor-api-<version>.jar` | What mods compile against (`compileOnly`). |
| `SHA256SUMS` | `sha256sum -c SHA256SUMS` checks all of the above. |

None of them contains game files. The builds are reproducible: the same sources give the same bytes.

## Release checklist

1. On a branch from `main`: set `version = "X.Y.Z"` in `build.gradle.kts` (the one `subprojects` line) and
   `Versions.ARBOR` in `agent/src/dev/danielstephenson/arbor/agent/Versions.java`. Bump the example mods'
   `requires-arbor` only if they need the new API.
2. In `CHANGELOG.md` rename `## Unreleased` to `## X.Y.Z (YYYY-MM-DD)` and add a new empty `## Unreleased`
   above it. The section becomes the release notes; check with `python3 -I scripts/release-notes.py X.Y.Z`.
3. Run `scripts/check-release-version.sh vX.Y.Z` and the full `./check.sh` (the gate needs the game files; it
   is not run in the release workflow).
4. Merge to `main` through a pull request.
5. Tag the merge commit and push the tag: `git tag vX.Y.Z && git push origin vX.Y.Z`. The workflow builds the
   assets, verifies `SHA256SUMS` and creates the release.
6. Verify: download the assets of the release into an empty folder and run `sha256sum -c SHA256SUMS`; check
   that `arbor-agent.jar` is byte-identical to a local `./gradlew releaseAssets` of the tag (reproducible
   build); open the release page and read the notes.
7. After the release: set `version = "X.Y.(Z+1)-SNAPSHOT"` (or the next minor) and `Versions.ARBOR` to
   the same version without `-SNAPSHOT` (`check.sh` compares the two), and tell the projects that pin the release (the sha256 values) about the new one.

A tag that is wrong is deleted and recreated before anyone downloads from it; a published release is never
edited, it is superseded by the next patch version.
