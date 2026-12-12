# Write your first mod in AssemblyScript (WebAssembly mods)

Arbor can load mods compiled to WebAssembly. They run in a sandbox (no files, no network, limited time and memory) on
the server thread. This page builds the demo mod and puts it on a server. The plan for other languages is in
[design/polyglot.md](design/polyglot.md). WebAssembly mods are server-side and an early preview (ABI version 1).

## What you need

- A server with Arbor 0.5.1 or later (with the world-protection events).
- `wasm-host.jar` (built with `./gradlew jars`, found in `build/jars/`), copied into the server's `mods/` folder.
- Node.js and npm to build the AssemblyScript example. The compiled demo is also checked in, so you can skip building.

## Build the demo

```sh
cd examples/wasm-assemblyscript
npm ci
npm run build
```

This writes `wasm-demo.wasm`. The example pins AssemblyScript 0.28.21 (Apache-2.0) in `package.json`.

## Install it

Copy `wasm-host.jar` and `wasm-demo.wasm` into the server's `mods/` folder and start the server. The log says
`loaded wasm mod wasm-demo` and `wasm [wasm-demo] assemblyscript demo loaded`. The file name without `.wasm` is the mod id.

- `/wasmhello` answers "Hello from WebAssembly (AssemblyScript), <you>!".
- Explosions centred inside the protected box (x and z 400 to 415) are cancelled; blasts next to it spare its blocks.

## Write your own

`assembly/index.ts` is the whole mod. It exports `on_load`, `on_command` and `on_before_explosion`, and
`assembly/arbor.ts` holds the imports:

| Function | Does |
|---|---|
| `arbor.log(text)` | writes a line to the server log |
| `arbor.registerCommand(name, id)` | registers `/name`; `on_command(id)` runs when it is used |
| `arbor.reply(text)`, `arbor.senderName()` | answer the sender of the current command |
| `arbor.subscribe(EVENT_BEFORE_EXPLOSION)` | get `on_before_explosion()` calls |
| `explosion.center(axis)`, `blockCount()`, `blockCoord(i, axis)` | read the explosion (axis 0, 1, 2 is x, y, z) |
| `explosion.removeBlock(i)`, `explosion.cancel()` | spare a block, or cancel the whole blast |

Build with `--runtime stub` (no garbage collector) as the example's `asconfig.json` does, and export
`abi_version` returning 1.

## Limits

Set in `config/wasm-host.properties`:

| Key | Default | Meaning |
|---|---|---|
| `fuel` | 20000000 | instructions per call |
| `time-ms` | 2000 | wall-clock milliseconds per call |
| `max-memory-pages` | 256 | 64 KiB pages (16 MiB) |
| `max-strikes` | 3 | failures before the mod is disabled |

A call that runs out of fuel or time is stopped, logged (`wasm mod NAME stopped in on_load: out of fuel ...`) and counts
a strike; the server keeps ticking. After the last strike the mod is disabled until restart. A failing event handler
lets the event go on.

## Removing a mod

Delete the `.wasm`. A Wasm mod adds nothing to the game's registries, so the world loads as before.

## Licences

Chicory (bundled in `wasm-host.jar`) and AssemblyScript (build tool only) are both Apache-2.0.

## API schema

`docs/api-schema.json` lists the whole Java API in a language-neutral form (events, types, methods). It is generated:
`./gradlew apiSchema` rewrites it and `./gradlew check` fails when it is stale.
