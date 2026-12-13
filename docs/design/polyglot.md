# Mods in any language (polyglot design)

Status: plan plus a working spike (milestone P1). Everything marked **[unverified]** has not been run.
Owner questions are collected at the end.

## Goal

Arbor mods should be writable in any language. Five tiers, from cheapest to most general:

| Tier | What | How it loads | Sandboxed | Status |
|---|---|---|---|---|
| 0 | Data mods (JSON/YAML: recipes, items, loot) | read by Arbor itself | yes (no code) | later lane |
| 1 | JVM languages (Kotlin, Scala, Groovy, Java) | native: a jar with an `ArborMod` service | no (full JVM) | works today |
| 2 | WebAssembly (AssemblyScript, Rust, Go/TinyGo, C, Zig, ...) | the `wasm-host` mod loads `mods/*.wasm` | yes | **spike in this PR** |
| 3 | Embedded GraalPy / GraalJS | an optional `graal-host` mod, polyglot context per mod | yes (context limits) | design only |
| 4 | Out-of-process sidecar (any language) | a local socket or stdio protocol | process boundary | design only |

The tiers share one API surface, described once in `docs/api-schema.json` (generated from the `api` module), so bindings
for each language are generated, not hand-maintained.

## Language-neutral API schema

`ApiSchemaTool` (`test/`) reflects over the compiled `dev.danielstephenson.arbor.api` classes and writes
`docs/api-schema.json`: schema version, every event registration (`Events.onX(Consumer<T>)` with payload type and whether
the payload is cancellable), and every type (kind, supertypes, constants, record components, methods with parameter names,
return types, default/static flags). Parameter names need `-parameters`, which the `api` module now compiles with.
`./gradlew apiSchema` rewrites the file; `./gradlew check` runs `apiSchemaCheck` and fails when the checked-in copy is
stale (the same pattern as the other generated files). The output is deterministic (sorted, no timestamps).

## Tier 2: WebAssembly

### Loading

`build/jars/wasm-host.jar` is an ordinary Arbor mod (id `wasm-host`) with Chicory 1.7.5 (Apache-2.0, pure-Java Wasm
interpreter, no native code) bundled in. On load it lists `mods/*.wasm` (the file stem is the mod id), parses each,
instantiates it under the limits below, checks the optional `abi_version` export (must equal 1), and calls `on_load`.
A module that fails to parse, links wrongly or traps in `on_load` is logged and skipped; the server and other mods go on.

Packaging: this spike uses a bare `mods/<id>.wasm`. A descriptor is the likely next step (see open questions): either a
jar containing `mod.wasm` plus `arbor-mod.properties` (so the Mods screen, dependencies and versions work as for every
other mod), or `mods/<id>.wasm` beside `mods/<id>.properties` with the same keys.

### ABI v1 (hand written, imports from module `arbor`)

Strings cross as `(ptr, len)` UTF-8 in the guest's linear memory. The host never keeps a guest pointer past the call.

| Import | Meaning |
|---|---|
| `log(ptr, len)` | log line, prefixed with the mod |
| `command_register(ptr, len, id)` | register `/name`; the host later calls `on_command(id)` |
| `reply(ptr, len)` | message to the current command's sender (valid only inside `on_command`) |
| `sender_name(buf, cap) -> len` | sender name copied into guest memory |
| `event_subscribe(event)` | event 1 = before-explosion |
| `explosion_center(axis) -> i32` | axis 0/1/2 = x/y/z, block coordinates |
| `explosion_block_count() -> i32`, `explosion_block(i, axis) -> i32` | read the live block list |
| `explosion_remove_block(i)` | drop block `i` from the blast |
| `explosion_cancel()` | cancel the whole explosion |

Exports: `on_load()`, `on_command(id)`, `on_before_explosion()`, optional `abi_version() -> i32`.

### Cancellable events and live lists

The guest never holds a reference to a host object. Instead the host keeps a **call context** for the duration of one
export call (current command sender, current explosion) and exposes it through the import functions above; outside a
call the context is empty and the imports do nothing. For the live list `ExplosionEvent.blocks()` the guest reads it by
index and **records removals by index**; the host applies them after the guest returns (`retainAll`), so a guest cannot
corrupt the list mid-iteration and a guest that traps half-way changes nothing. `cancel` sets a flag applied the same
way. Generalising this: the generated ABI exposes every `List<T>` of an event payload as a `count` + `get(i, field)` pair and
`remove(i)`, every cancellable payload as `cancel()`, and every record as scalar getters. **[unverified]** for lists of
non-scalar elements and for events with several lists; the explosion path is proven.

### Threading

Every call into a guest runs on the **server thread**, inside the same event dispatch as a Java mod's handler. Chicory
instances are not thread safe and nothing runs in parallel: one call at a time per module, no guest threads (Wasm
threads are not enabled). Calls that block block the tick, which is why the limits below exist. Async work (timers,
HTTP) is not in ABI v1; it would be host-driven callbacks (`on_timer(id)`) and never a guest thread.

### Sandbox limits

All four are configurable in `config/wasm-host.properties` and enforced by the host:

- **Fuel** (`fuel`, default 20,000,000 instructions per call): Chicory's `ExecutionListener` runs per instruction; the
  counter resets at each call. Exhaustion throws and the call is aborted.
- **Wall clock** (`time-ms`, default 2000 ms per call; a cold JVM interprets slowly and a first call measured over 100 ms, then over 500 ms, on a loaded box): checked every 1024 instructions, so a slow host call cannot
  stretch it more than a little.
- **Memory** (`max-memory-pages`, default 256 pages = 16 MiB): passed to Chicory as `MemoryLimits`; `memory.grow` beyond
  it fails inside the guest.
- **Strikes** (`max-strikes`, default 3): each fuel/time/trap failure is a strike, logged with the mod, export and strike
  count. After the last strike the module is disabled (logged once) and never called again until restart.

There is no filesystem, network, clock or randomness import, so a module can only do what the ABI offers. The unit check
(`wasm-host/src-check`, run by `./gradlew check`) proves an infinite loop is stopped quickly by fuel and by time, logged,
and disabled after the strikes, and that a clean module is untouched. Failure of a *cancellable event* handler is
fail-open (the event proceeds); see open questions.

### Removal safety

A Wasm mod registers nothing in the game registries (no items, blocks, entities): in ABI v1 it can only add commands,
listen to events and log. Removing the `.wasm` therefore leaves a world that loads exactly like one that never had it.
When a later ABI adds content (items, recipes), it goes through the same `Content` path as Java mods, so the existing
virtual-item and stand-in saving rules (`docs/hooks.md`, `docs/design-registries.md`) apply unchanged: the guest only
supplies ids and numbers, Arbor owns the registration.

### Performance

Chicory interprets. That is fine for event glue (the demo runs a few hundred instructions per call) and not for
per-tick heavy work. Chicory also offers a build-time Wasm-to-bytecode compiler **[unverified here, not tried]**; it
is the obvious upgrade if mods turn out CPU heavy and would keep the sandbox (the fuel hook would move to a compiled
instrumentation pass).

### Per-language bindings

AssemblyScript has a hand-written `assembly/arbor.ts` in this spike. The plan is to generate, from `docs/api-schema.json`:
(a) the host import table and dispatch (Java), (b) one binding file per guest language: AssemblyScript, Rust (`no_std`
crate), TinyGo, C header, and later Python/JS stubs for the Graal tier. The schema carries what a generator needs: names,
parameter and return types, cancellable events, default/static flags. What it does not carry yet (ownership of strings,
which list elements are scalars, which methods are server-thread-only) is added as annotations on the Java API **[unverified]**
before generating anything beyond the explosion event.

## Tier 3: GraalPy / GraalJS (design only)

An optional `graal-host` mod bundling the Graal polyglot API. One `Context` per mod with
`allowAllAccess(false)`, host access limited to a generated facade of the API (not raw Java reflection), a statement
limit through `ResourceLimits`, and calls on the server thread. Pros: real Python and JS, no compile step. Cons: tens of
MB of jars, runs best on a GraalVM JDK, and the host-access facade must be audited. **[unverified]**: Graal on the stock
JDK 25 in the test setup, and the size of the resulting distribution. Not started.

## Tier 4: out-of-process sidecar (design only)

A mod (Java) starts or connects to a child process and speaks a line-delimited JSON protocol over stdio or a loopback
socket (message ids, events pushed to the sidecar, API calls pulled back). Because the round trip is asynchronous the
protocol is **not allowed to cancel hot events**: cancellable events are offered as *observe only*, or the host waits
with a hard timeout (a few ms) and fails open. The sidecar can use any language and any library, at the price of no
sandbox (it is a normal process; only the owner decides what to run) and an extra process to supervise. The schema is
the same, so generated clients exist for the same languages.

## Milestones

- **P1 (this PR):** schema generator and stale check, `wasm-host` spike, AssemblyScript demo, limits and their unit
  check, real-server proof, design and user docs.
- **P2:** descriptor/packaging, Mods screen entry for wasm mods, hot-reload on `reload`, more events (block break,
  chat, join) generated from the schema, config values for a mod.
- **P3:** generated bindings (AssemblyScript, Rust) and a Rust demo mod; CI job with the toolchains.
- **P4:** content from Wasm (items/recipes through `Content`).
- **P5:** sidecar protocol and a Python client; **P6:** `graal-host` if still wanted.

## Risks

- Chicory is young and interpretive; a performance cliff or an interpreter bug is possible. Mitigation: it is optional,
  fuel-limited, and the Java API is untouched.
- An ABI is a promise. v1 is small and versioned (`abi_version`); additions are new imports (old modules keep linking),
  never changed signatures.
- Strings and lists copy across the boundary; very large payloads (a 10k-block explosion) cost an import call per block.
  Batch imports (bulk read into guest memory) are the fix **[unverified]**.
- Fuel counts Wasm instructions, not host time, so a guest that calls an expensive import in a loop is limited only by
  the wall-clock check.
- Toolchain breadth: only AssemblyScript is tested; Rust/TinyGo/C should link against the same imports but have **not
  been tried here** (no such compilers on the dev box).

## Licences

- Chicory (`com.dylibso.chicory:runtime`, `wasm`): Apache-2.0, bundled into `wasm-host.jar`.
- AssemblyScript (`assemblyscript` on npm, used only to build the demo): Apache-2.0. The compiled `wasm-demo.wasm`
  contains no AssemblyScript runtime (`--runtime stub`).
- The demo module and the ABI bindings in this repository are under the repository's own licence.

## Open questions for the owner

1. **Fail-open or fail-closed?** When a Wasm handler for a cancellable event traps or runs out of fuel, the event
   currently proceeds (fail-open). For protection mods fail-closed (cancel) may be safer. Per-mod setting?
2. **Default limits:** 20M instructions / 2000 ms / 16 MiB / 3 strikes. Too generous or too tight for the target mods?
3. **Packaging:** bare `mods/x.wasm`, a jar with `mod.wasm`, or `.wasm` plus a properties file?
4. **Distribution:** ship `wasm-host.jar` in the standard zip and installer, or keep it an optional download?
5. **Graal tier:** worth the size and the GraalVM requirement, or skip in favour of Wasm plus sidecar?
6. **Sidecar scope:** observe-only events, or allow short-timeout cancellation?
7. **Which languages get generated bindings first:** AssemblyScript and Rust, anything else?
8. **Async model:** host-driven timer callbacks only, or also a request/response import for slow operations?
9. **Performance:** is the interpreter enough, or should the Chicory compiler be evaluated early?
