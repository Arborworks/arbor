# Changelog

## Unreleased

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
