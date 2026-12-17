# Design: images on maps for vanilla clients (26.3)

Goal: a mod shows a 128 x 128 picture on a filled map that an unmodified client sees in hand and in an item frame. Facts below come from `javap` on the 26.3 server jar (`CLEANROOM.md`, row of 2026-12-15).

## Two designs

**(a) The game's own saved maps, locked, pixels in the world's map data (chosen).** A filled map item carries `map_id` (a `MapId`); the client shows whatever `MapItemSavedData` it was sent for that id. Arbor takes a fresh id from `ServerLevel.getFreeMapId` (the game's counter), builds locked saved data with the pixels in `colors`, and stores it with `setMapData`. The game saves it as `data/minecraft/maps/<id>.dat`, sends the usual map packets to holders and to players who see a frame, and a cartography table copies the stack with the same id. Removing the mod leaves an ordinary locked map with its picture; the counter has moved on, so no later map can take the id; nothing in the world refers to a mod.

**(b) Packet-only.** Send `ClientboundMapItemDataPacket` for an id the server holds no data for. The stack in the inventory still holds `map_id = N`, which survives in saved players and item frames, while the server knows nothing about N: after removal the item shows a blank map, and the next real map the game allocates gets id N and is shown with the old picture to whoever holds the stale item (or the picture is overwritten on every join). To be safe the mod would have to invent ids and keep them out of the game's counter, which it cannot do without writing the counter, i.e. (a) anyway. Rejected: leaves ids dangling and risks showing or overwriting a real map.

## Consequences of (a)

- **Allocating ids.** Always `getFreeMapId`; no id is ever reused for a new picture. A mod that wants "one picture per player" allocates once and keeps the id (its own data store), then redraws.
- **Changing pixels.** `updateColor` for changed pixels only; the game marks them for every `HoldingPlayer` and sends a patch. One id has one picture however many copies exist.
- **Never touching a player's map.** `MapImages.get` and `setPixels` act only on a map that is locked, scale 0 and has a centre beyond the world border built from the mod id's hash (vanilla centres are the 128-block square of the player, so inside the border). No vanilla step turns a picture map into another saved map: crafting/cartography copy the stack, scaling and locking are refused for a locked map. The mark is a guard against mistakes, not a security boundary between mods whose ids share 30 hash bits.
- **Cartography table copying.** Gives a stack with the same `map_id`; every copy follows redraws.
- **Main thread.** All calls check `MinecraftServer.isSameThread()` and throw IllegalStateException elsewhere (saved data is not thread-safe).
- **Limits.** 256 new pictures per mod per run (each is a map file of about 16 kB that stays), exact size, name and lore caps. The mod's own ids are not listed by Arbor; a mod stores them.
- **Palette.** 61 colours x 4 shades; nearest colour by weighted RGB distance; alpha under 128 is transparent. Photographs are approximated; flat art (emblems) is exact where its colours are in the palette.

## Not verified

The mark values (centre beyond +-30 million blocks) must load and save in the game's map codec: expected from the codec being plain ints, but only the real-server proof in `scripts/run-test-server.sh` (written, not run) will show it.
