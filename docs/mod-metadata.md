# Mod metadata, load order, isolation and services

Everything here is Arbor's own design; it names no game class.

## `arbor-mod.properties`

A Java properties file at the root of the mod jar, next to `META-INF/services/...ArborMod`. It is
optional: a jar without one loads as before (its `ArborMod.id()`, version `unknown`, no dependencies).

| Key | Meaning |
|-----|---------|
| `id` | Required. Must equal the mod's `ArborMod.id()` (`[a-z0-9_-]{1,64}`), or the mod is skipped. |
| `version` | Dotted numbers, optional `-suffix` (`1.2.0`, `2.0-beta`). Default `unknown`. |
| `name`, `description` | Free text. Name defaults to the id. |
| `authors` | Comma-separated. |
| `requires-arbor` | Lowest Arbor API version the mod needs (a mod can read the running one from `context.arborVersion()`). Too new: the mod is skipped. |
| `depends` | Comma-separated mod ids, each optionally `id>=1.2`. All must be loaded (and new enough). |
| `optional-depends` | Same syntax. Loaded before this mod when present; absence is fine. |
| `experimental` | Comma-separated experimental features the mod opts into. Today only `registries` (needed by `content().registerItem` and `registerBlock`; removing such a mod later leaves vanilla stand-in items, see docs/hooks.md "Lossless registered items"). |

```properties
id=svc-consumer
version=1.0.0
name=Test Consumer
authors=Ann, Bob
requires-arbor=0.1.0
depends=svc-provider>=1.0.0
optional-depends=some-addon
```

Versions compare numerically per part (`1.10.0` is newer than `1.2.0`); a `-suffix` is ignored and
missing parts count as 0. An unreadable descriptor (no `id`, a bad version) skips that jar's mod with a
log line.

## Reading it from a mod

`ModContext` (all additions are default methods, so existing mods compile unchanged):
- `loadedMods()` is unchanged (ids in load order); `modInfos()` returns `List<ModInfo>` records (id,
  version, name, description, authors, requiresArbor, depends, optionalDepends) in load order and
  `modInfo(id)` finds one. Both are live views, complete once loading has finished.
- `arborVersion()` is the loader's API version.

On the client, the Mods screen shows what the descriptor says: client mods as `id`, `v<version>` and `name`
(`name` falls back to the id), server mods (the handshake list) by id. `description` and `authors` are not shown
there; read them with `modInfos()`.

![The Mods screen: client mods with version and name, server mods by id](media/guide-mods-screen-greeter.png)

## Load order and validation

1. Duplicate id: the first jar (by file name) wins, the later one is not loaded.
2. `requires-arbor` newer than the agent: not loaded.
3. A required dependency that is missing, too old, or was itself rejected: not loaded (repeats until
   stable, so a chain is rejected end to end).
4. A dependency cycle: every mod on the cycle is not loaded; mods that only depend on it follow by rule 3.
5. The rest load dependencies first; among mods that are ready, the smallest id goes first, so the order
   is the same on every run for the same set of mods.
6. A dependency whose `onLoad` throws counts as missing: its dependents are skipped too.

Each rejection is one line, for example:

```
[arbor] mod missing-dep not loaded: missing dependency no-such-mod
[arbor] mod old not loaded: dependency lib>=2.0 is only version 1.0.0
[arbor] mod new not loaded: needs Arbor 0.2.0 or newer, this is 0.1.0
[arbor] mod cyc-a not loaded: dependency cycle between cyc-a, cyc-b, cyc-c
[arbor] mod dup not loaded: duplicate id (version 2; already using version 1)
```

An optional dependency that is present but older than its minimum only logs a line; the mod loads.

## Isolation

An exception from a mod never reaches the game or another mod. Entry points (`id()` / construction),
`onLoad`, event listeners, commands, scheduled tasks, key callbacks and network handlers are caught per
mod and logged as `[arbor] mod X failed in <where>: <exception>`, where `<where>` is `onLoad`, `entry
point`, the event name (`server_tick`), `command /name`, `scheduled task`, `key <id>` or `network
<channel>`. Each (mod, where) logs once, then again at its 10th, 100th, 1000th ... failure with the
count (`... failed in server_tick again (100 times so far): ...`), so a listener that throws every tick
cannot flood the console. A mod that fails in `onLoad` is unloaded (its services are dropped) and the
others load.

## Services between mods

```java
// in the provider mod (its jar defines Greeter)
context.services().provide(Greeter.class, who -> "Hello, " + who);
// in a dependent mod (compiled against the provider's jar, `depends=provider`)
context.services().lookup(Greeter.class).ifPresent(g -> g.greet("you"));
```

One provider per type (a second `provide` throws `IllegalStateException`); `lookup` returns an empty
`Optional` if nobody provides it. List the provider in `depends` so it loads (and provides) first.

Class loading: every jar in `mods/` is on one shared class loader whose parent is the agent's (which
holds the API), so a dependent mod sees the provider's classes and `Greeter` is the same class on both
sides. The flip side is that a mod can also see classes of mods it did not declare; declare what you use.
Two jars that ship the same class name share it (the first jar wins), so keep mod packages unique.

## Proof

`./gradlew :test:robustnessTest` (also part of `./gradlew check`, offline) and the real-server run in
`check.sh` (prints `robustness: provider/consumer service call, ...`). The test mods are in `tests/mods/`.
