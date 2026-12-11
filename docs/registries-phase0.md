# Phase 0 findings for virtual items (A0), Minecraft 26.3

Scope: the checks of `docs/design-registries.md` section 7 (phase 0) that matter for **items** under
approach A0 (registry-less virtual content, accepted by the owner 2026-12-07). Blocks, tags, chunk
palettes, `PackRepository` and the A1/B scans are not covered here. Every game name below was read
with `javap -p` / `javap -c` on the official 26.3 jars (server inner jar, client jar); the runtime rows
were observed on a real 26.3 dedicated server with the scripted bot (`./check.sh`, see "Runtime proofs").

**Verdict: nothing blocks phase 1a.** A virtual item is a vanilla `ItemStack` plus persistent,
network-synchronized components; the server, the client protocol and the save format already carry it.

## Findings

| # | Question | Finding | Verified by |
|---|----------|---------|-------------|
| 1 | Can a stack carry extra state without a registry entry? | Yes. `ItemStack(ItemLike, int)`, `ItemStack.set(DataComponentType<T>, T)`, `getComponentsPatch()`; a stack is its item plus a `DataComponentPatch` over the item's prototype components. | javap `ItemStack`, `DataComponentPatch` |
| 2 | Components needed: type, value class | `DataComponents.CUSTOM_DATA` (`CustomData`, `CustomData.of(CompoundTag)`, `CompoundTag.putString`), `ITEM_NAME` and `CUSTOM_NAME` (`Component`), `ITEM_MODEL` (`Identifier`), `LORE` (`ItemLore(List<Component>)`), `MAX_STACK_SIZE` (`Integer`). | javap `DataComponents`, `CustomData`, `ItemLore` |
| 3 | Is each component saved and sent? | A type is **transient** (neither saved nor sent) exactly when `DataComponentType.codec()` is null (`isTransient` = `codec() == null`); `DataComponentType$Builder` has `persistent(Codec)` and `networkSynchronized(StreamCodec)`. All six above are real, non-transient types: they were saved and sent in the runs below. | javap `DataComponentType`, `$Builder`; runtime rows 5 and 7 |
| 4 | How does a stack reach the client? | `ItemStack.OPTIONAL_STREAM_CODEC`: count varint (0 = empty), item = registry index varint, then `DataComponentPatch.STREAM_CODEC`: added count varint, removed count varint, per added entry the component type index varint plus the value in that type's own stream codec, per removed entry the type index. Carriers: `ClientboundContainerSetContentPacket`, `ClientboundContainerSetSlotPacket` (container id varint, state id varint, slot short, stack), `ClientboundSetPlayerInventoryPacket` (slot varint, stack), `ClientboundSetCursorItemPacket`. Only the **item index of the stand-in** ever travels: no new numeric id. | javap `ItemStack$1`, `DataComponentPatch$3`, the four packets; protocol ids from the data-generator `packets.json` / `registries.json` (regenerated into a scratch folder, not kept) |
| 5 | Does the vanilla wire format really carry our components? | Yes: the bot decoded `1x minecraft:emerald` with `item_name`, `item_model`, `lore`, `custom_data` and `max_stack_size` from the real server's set-slot / container-content packets. | runtime proof, `bot.log` |
| 6 | Give path | `Player.getInventory()` then `Inventory.placeItemBackInInventory(ItemStack, Prediction)`: adds to a slot, drops what does not fit (`Inventory.add` alone would leave the remainder in the stack). `Prediction.SERVER_ONLY` is the value for a server-initiated give. The client is told by the normal container sync; Arbor sends no packet of its own. | javap `Inventory`, `Prediction`; runtime proof |
| 7 | Is it persisted as plain vanilla data? | Yes. After a restart the stack came back, and a **plain vanilla server (no agent, no mods)** loaded the same world, sent the ruby to the client and printed it in `data get entity <player> Inventory` as ordinary NBT (`minecraft:custom_data` with `arbor_id`). | runtime proof (`console3.log`) |
| 8 | Resolving the stand-in | `BuiltInRegistries.ITEM` is a `DefaultedRegistry` with default key `air`: `getValue(Identifier)` of an unknown id returns **air**, not null, so Arbor checks `containsKey(Identifier)` first (a bad stand-in is refused with a log line, never an air stack). `Identifier.tryParse` returns null for a malformed id. | javap `Registry`, `Identifier`, design section 1 |
| 9 | `Bootstrap.validate`, `getMissingTranslations`, `CreativeModeTabs.validate` | `Bootstrap.bootStrap` calls `CreativeModeTabs.validate` and `LootContextParamSets.validate` after `BuiltInRegistries.bootStrap`; `Bootstrap.getMissingTranslations` only builds a set (`checkTranslations` over the registries). `CreativeModeTabs.validate` contains an `athrow` (relevant to A1 entries only). **A0 adds nothing to any registry, so none of these can see mod content**; with the example mod loaded the log has no "Missing translations" line (checked in `check.sh`). Whether `validate` throws for an A1 entry stays open (not needed for A0). | javap `Bootstrap`, `CreativeModeTabs`; runtime grep |
| 10 | What does a client do with an `item_model` it has no definition for? | `ModelManager.getItemModel(Identifier)` is `bakedItemStackModels.getOrDefault(id, missingModels.item())`: an unknown model id renders the **missing-item model** (the game's own "missing" placeholder), not the stand-in's model. | javap client `ModelManager`, `ItemModelResolver` |
| 11 | Stacking / merging | Stacks merge only when item and components are equal (`ItemStack.isSameItemSameComponents`), so a ruby never merges with a plain emerald, and two rubies merge normally. | javap `ItemStack` (not run) |
| 12 | Resource pack push | `ClientboundResourcePackPushPacket` = UUID, url (string), sha1 hash (string, max 40), required bool, optional prompt component; configuration id 9, play id 82; the client answers `ServerboundResourcePackPacket` = UUID + `Action` enum varint (`SUCCESSFULLY_LOADED` 0, `DECLINED` 1, `FAILED_DOWNLOAD` 2, `ACCEPTED` 3, `DOWNLOADED` 4, `INVALID_URL` 5, `FAILED_RELOAD` 6, `DISCARDED` 7), configuration id 6, play id 50. `DedicatedServerProperties` reads `resource-pack`, `resource-pack-sha1` (`resource-pack-hash` deprecated), `resource-pack-id` (a UUID; a default is made with a warning if missing), `require-resource-pack`, `resource-pack-prompt`. On this server the push is sent in the **configuration** state. | javap + strings; runtime proof |
| 13 | Pack layout | Item definition `assets/<ns>/items/<name>.json` = `{"model": {"type": "minecraft:model", "model": "<ns>:item/<name>"}}` and model `assets/<ns>/models/item/<name>.json` (`parent minecraft:item/generated`, `textures.layer0`), exactly the shape of the game's own `assets/minecraft/items/emerald.json` and `models/item/emerald.json` (client jar). `pack.mcmeta`: the client jar has no sample; the test pack uses the `pack` object of the game's bundled **data** packs (`description`, `min_format`, `max_format`) with the resource format 97 from `version.json`. **Verified on the real 26.3 client (2026-12-07):** `scripts/run-test-client.sh` pushes this pack, the client accepts it (its `servers.dat` entry has `acceptTextures 1b`, javap of `ServerData.read` / `ServerData$ServerPackStatus.FIELD_CODEC`) and draws the ruby with the pack's model; the steps assert the hotbar pixel. Without the pack the client draws the missing-model texture. | client jar listing; `unzip -p` of a bundled data pack's `pack.mcmeta` |

## Consequences for the design

- **Phase 1a is unblocked.** Identity is `custom_data.arbor_id = "<mod>:<name>"`; display is `item_name`
  (or `custom_name`), `lore`, `item_model`, `max_stack_size`.
- **Name component choice.** `item_name` is the item's base name (not italic, replaced by an anvil
  rename); `custom_name` is what an anvil sets (italic). The API offers `name` = `item_name` as the
  default and `customName` for the italic form.
- **The `item_model` caveat (finding 10) is real.** A client that declines or fails the pack, and any
  client after the mod is removed while the stack keeps its `item_model`, shows the missing-item
  model, not an emerald. This is cosmetic (the data stays valid vanilla data) but it weakens "removal
  leaves an ordinary stand-in item". Mitigations for later: keep the pack configured after removal; offer
  items without `item_model` (they look like the stand-in everywhere); or, later, set `item_model`
  per player only after that client answered `SUCCESSFULLY_LOADED` (needs a per-player rewrite of the
  outgoing stack, an A1-style seam, not v1).
- **Never auto-rewrite NBT** (owner decision): the example removal run shows nothing needs rewriting.
- **Open, not needed for A0 items:** `custom_data` as a recipe ingredient, item behaviour hooks
  (lane A owns `onBeforeItemUse`), A1 validation.

## Runtime proofs (what `./check.sh` prints)

`scripts/run-test-server.sh` (bot mode) now also proves, on a real 26.3 server on a fresh flat world:

1. The configuration state pushes the test pack (`resource pack push: url=http://127.0.0.1:<port>/pack.zip
   sha1=<40 hex> required=False`), the bot downloads it from the loopback server and the sha1 **matches**.
2. The bot runs `/ruby`; the server logs `gave 1 x hello-arbor:ruby (stand-in minecraft:emerald) to ArborBot`
   and the client receives `1x minecraft:emerald {custom_data={'arbor_id': 'hello-arbor:ruby'}, item_name='Ruby',
   item_model=hello-arbor:ruby, lore=[...], max_stack_size=16}`.
3. After a server restart (mod loaded) the saved ruby is in the inventory sent on join.
4. **Mod removal**: the same world on the plain game jar with no agent and no mods: the ruby is in the join
   inventory, `data get entity ArborBot Inventory` shows `minecraft:custom_data` with `arbor_id`, and the
   log has no error or `[arbor` line.

Real-client proof (the model actually rendering from the pack) is still owed: it needs the client harness.

---

# Phase 2-4: really registered items (design A1 on both sides), Minecraft 26.3

Lane R, 2026-12-07. Scope: **items only** (blocks: see "Phase 0 for blocks" below). Every name
below was read with `javap -p` / `javap -c` on the 26.3 server and client jars; rows marked *run* were observed
on the real 26.3 server, the real 26.3 client (Xvfb) or the plain game. Proof scripts: `scripts/run-test-registry.sh`
(server, bot, plain game), `scripts/client-steps-registry.sh` (Arbor client), `scripts/client-steps-vanilla-gem.sh`
(plain client probe; run by hand, not part of `check.sh`).

## Phase 1 research (registry order, freezing, sync, unknown ids, saves)

| # | Question | Finding | Verified by |
|---|----------|---------|-------------|
| R1 | Where can an entry be added? | `BuiltInRegistries.bootStrap()` = `createContents()`, `freeze()`, `validate(REGISTRY)` (both jars; the client's `Main` calls `Bootstrap.bootStrap` too). The private static `freeze()V` is the last moment: hooked at its entry (`registries_open`; the subject is the class constant, because the method is static with no arguments). Same class and method on both sides. | javap -c server and client jars; TransformCheck `ok ... freeze()V` for both; *run*: item registered |
| R2 | How is an item registered? | Public API only: `new Item$Properties()`, `.setId(ResourceKey)`, `.stacksTo(int)`, `new Item(Properties)` (its constructor calls `BuiltInRegistries.ITEM.createIntrusiveHolder`, which needs the unfrozen registry, and `DATA_COMPONENT_INITIALIZERS.add(id, ...)`), `ResourceKey.create(Registries.ITEM, Identifier)` and the public static `Registry.register(Registry, ResourceKey, Object)`. The private `Items.registerItem` is not needed. | javap -c `Item.<init>`, `Items.registerItem`; *run* |
| R3 | What id does it get? | Appended: ids are insertion order, so the first mod item gets the vanilla item count (**1658** in 26.3; vanilla is 0..1657). Two sides agree only if they register the same ids in the same order; Arbor sorts by id (independent of mod load order) but the **set** must be identical. | *run*: server log `registered item hello-registry:gem (id 1658)`, bot sees `item#1658` |
| R4 | Default components | `Item$Properties.finalizeInitializer` sets `ITEM_NAME` (`Component.translatable("item.<ns>.<path>")`) and `ITEM_MODEL` (`<ns>:<path>`) **after** any component the mod set, unconditionally. So the name is a language key: a client shows the raw key unless it has the translation. The Arbor client adds `item.<ns>.<path>` = the spec's name to its language table (`client_language` hook). The model is `<ns>:<path>`, served by a resource pack as in A0. | javap -c `Item$Properties`; *run* (screenshot) |
| R5 | Network registry sync for items, blocks, components | None: `BLOCK`, `ITEM` and the other STATIC registries are not in `RegistryDataLoader.SYNCHRONIZED_REGISTRIES`. Item stacks travel as the **numeric registry index** (`ByteBufCodecs.holderRegistry(Registries.ITEM)`; decode = `IdMap.byIdOrThrow`). No mod data component types were added or studied. | design section 2 + javap -c `IdMap.byIdOrThrow` |
| R6 | What does a vanilla client do with an unknown item id? | `IdMap.byIdOrThrow` throws `IllegalArgumentException`, netty wraps it, and the client **disconnects**: `Client disconnected with reason: Internal Exception: io.netty.handler.codec.DecoderException: Failed to decode packet 'clientbound/minecraft:set_entity_data'` (the dropped-item entity `/give` spawns; the inventory packets fail alike). The player sees a generic "Internal Exception" screen. No crash, no save damage. | *run*: plain 26.3 client (`ARBOR_CLIENT_VANILLA=1 ... client-steps-vanilla-gem.sh`) |
| R7 | What does the save format store? | Items by **name** (`id:"hello-registry:gem"`), never by number. | *run*: `data get` output |
| R8 | What does the plain game do on load with an unknown item id? | It **drops only the unknown stack** and logs a `WARN` "Serialization errors ... Unknown registry key in ResourceKey[minecraft:root / minecraft:item]: hello-registry:gem" (seen from `BlockEntity`, `EntityStorage`, `PrepareSpawnTask` for the player). No crash, no refusal to load, no loss of neighbouring stacks. Tested on a world saved with the mod: player inventory (diamond and stone kept), chest (gold kept), barrel (loads, empty), a **shulker box holding the item** (kept with its other contents; only the unknown stack inside is dropped), a dropped item entity (dropped; a neighbouring apple entity kept). | *run*: `scripts/run-test-registry.sh` stage 3, plain game, no agent |

## Phase 2: registered item, server

API: `ModContext.content().registerItem("<mod>:<name>", ItemSpec)` in `onLoad` only (a later call throws:
the window is closed). `spec.name()` becomes the client language entry, `spec.maxStack()` the stack size;
`spec.standIn()` is required and validated: what the item is saved as (phase 4). `ItemHandle.give(player, n)` of a registered item puts
a real stack in the inventory; `/give @p mod:thing` works on the stock server. With nothing registered,
`registries_open` does nothing.

*Run* (`scripts/run-test-registry.sh` stage 1): `registered item hello-registry:gem (id 1658)`,
`/give ArborBot hello-registry:gem 3` -> `Gave 3 [item.hello-registry.gem] to ArborBot`, the API give logs
`gave 1 x hello-registry:gem (registered item) to ArborBot`, and the vanilla-protocol bot receives
`3x item#1658` (outside the vanilla range, as R3/R6 predict). After a restart with the mod the saved stacks are
back (stage 2).

**Vanilla clients (decision).** A server with registered items cannot serve a client without them (R6): the
item reaches the client in a give, a drop, a container or the saved inventory sent on join. Arbor does not
rewrite stacks per player (owner decision, round 3). So the server **requires the same registered items**: on
join it sends `arbor/registry` (the sorted id list); an Arbor client answers with its own; a player whose answer
is missing or different is removed with a readable message after 100 ticks (`-Darbor.registry.grace-ticks=N`;
`N <= 0` turns the gate off, used by the bot stages). *Run* (stage 4): `removing ArborBot: This server needs the
Arbor client with its registered items (hello-registry:gem)` and the client's `lost connection` carries that
text. Limit (round 3): the saved inventory is sent before the check, so a vanilla client whose saved inventory already
holds a registered item hit the decoder (R6) first. **Round 4 fixed it:** the query and the refusal now happen in the
configuration phase (docs/hooks.md, "Login-phase registry gate"), before the player is placed and before any item is sent. Servers that must stay open to vanilla clients should use
virtual items (A0).

## Phase 3: client side

The same mod jar (`hello-registry`, `side()` aware) goes into the server's and the client's `mods/` folder.
`onLoad` runs before game classes load on both sides, and the same `registries_open` hook registers the item in
the client's own registry before its freeze (same method on the client). No other client work: there is no
client registry sync, and the item renders through the usual `items/<name>.json` definition from the pushed pack.

*Run* (real 26.3 client on Xvfb, `scripts/client-steps-registry.sh`): the client logs
`registered item hello-registry:gem (id 1658)` and `network: registered items match the server's
(hello-registry:gem)`; the server logs `ArborDev has the same registered items`; `/give ArborDev
hello-registry:gem 5` puts five in the hotbar drawn with the pack's blue gem model
(`docs/media/registered-gem.png`, asserted by a hotbar pixel); the client stays connected. A client with a
**different** list is removed by the server with a message naming both lists; only the "no answer" path
(stage 4) was run, not a second differing mod.

## Phase 4: save safety (the owner's first fear)

Round 3 verdict (R8, plain game, no stand-ins): a world holding registered items loads on the plain game with the
mod removed, but the plain game **drops the registered stacks** with a warning, and the next save makes that
permanent. That was the first design: stand-in writing was analysed (replace `ItemStack.MAP_CODEC` during class
initialization by a generated `MapCodec`; a patch computed against the registered item's defaults does not fit onto
the stand-in's) and not built.

**Round 4 (lane B) built it, with a smaller change:** see `docs/hooks.md`, "Lossless registered items". The codec is
not replaced: the "id" and "components" field getters of the `ItemStack` and `ItemStackTemplate` record codecs are
wrapped, and the constructors the codecs call get rewritten arguments. The patch mismatch disappears because the
patch is written unchanged (relative to the registered item) plus the identity, name and stack size the stand-in
needs, and read back by removing exactly those. Proven on the real server (`scripts/run-test-registry.sh`, stages
2, 3 and 5): inventory, ender chest, chest, nested shulker box, barrel, shulker box block and item, dropped item,
item frame; with the mod they are registered items (components intact), without it stand-ins with no warning and
nothing dropped, with the mod re-added registered items again. The R8 table row above describes the old behaviour
(no stand-ins) and is kept as the record of the first measurement. `ItemSpec.standIn` is now required and
validated.

## Phase 0 for blocks (measured, lane C, 2026-12-07)

The gate of the analysis above ("what does the plain game do with a chunk section that names a block it does not
know?") was measured on the real 26.3 server before any API was built. The unknown block was produced honestly: the
agent registers `hello-registry:marble` at `registries_open` (names below), `/setblock` places it, the world is
saved, then the **plain game (no agent, no mod)** loads the same world. Hand-run script:
`scripts/measure-unknown-block.sh` (three runs; `scripts/dump-sections.py` reads the region files, read-only).

| # | Question | Finding | Verified by |
|---|----------|---------|-------------|
| B1 | How is a block registered? | `BlockBehaviour$Properties.of()` (public static), `.setId(ResourceKey)`, `.strength(float, float)`; `new Block(Properties)` (its constructor calls `BuiltInRegistries.BLOCK.createIntrusiveHolder`, then builds the `StateDefinition` and registers the default state, so one plain block = one state); `Registry.register(BuiltInRegistries.BLOCK, key, block)`. | javap -c `Block.<init>`; *run* |
| B2 | Where do state ids come from? | `Block.BLOCK_STATE_REGISTRY` (`IdMapper`) is filled by a loop at the end of the `Blocks` static initializer: for every block, every state of `getStateDefinition().getPossibleStates()`: `IdMapper.add(state)` then `state.initCache()`. The agent repeats that loop for its own block. The first mod state gets id **35723** (vanilla states are 0..35722). | javap -c `Blocks.<clinit>` tail; *run* log `registered block hello-registry:marble (1 state(s) from state id 35723, block item id 1659)` |
| B3 | Block item | `new BlockItem(Block, Item$Properties)` with `setId` and `useBlockDescriptionPrefix()`, plus `registerBlocks(Item.BY_BLOCK, item)` (what `Items.registerBlock` does), registered in `BuiltInRegistries.ITEM` under the same id. The item name is the language key `block.<ns>.<path>`; the Arbor client adds it to its language table (`client_language` hook, as for items). | javap -c `Items.registerBlock`, `BlockItem`; *run* |
| B4 | **Does the plain game load a world with an unknown block?** | **Yes. No crash, no refusal, no regeneration.** The server starts normally (`Done`). For each section that names the unknown block it logs one line at ERROR level: `Recoverable errors when loading section [0, -4, 0]: (Failed to parse either. First: Unknown registry key in ResourceKey[minecraft:root / minecraft:block]: hello-registry:marble; Second: Not a map: "hello-registry:marble" -> using default)`. The section is **read with the default block state (air) in place of the unknown entry**. | *run*: `m2.log`, three marble sections in two chunks gave three lines |
| B5 | What else in the section or chunk is kept? | **Everything else.** In the same section (y -64..-49): the flat-world bedrock, dirt and grass, a diamond block, a gold block, an emerald block and a chest **with its contents** all stayed (`data get block` shows the emerald). In a second section of the same chunk an iron block stayed; in the neighbouring chunk a lapis block stayed; a chunk with no marble was untouched. Only the three marble positions became air. The chunk stayed `status=minecraft:full` (not regenerated). | *run*: 15 positions probed with `execute if block`, region palettes before and after |
| B6 | Is the loss permanent? | Yes, after the plain game's next save. The region file palette written by the plain game no longer lists `hello-registry:marble` (before: `[..., "hello-registry:marble", ...]`; after: only vanilla names). A third plain start prints no error and reads identical blocks. | *run*: `scripts/dump-sections.py` before/after, `m3.log` has 0 ERROR lines |
| B7 | What did the plain save write for the missing block? | The block is air: a hole where the block was. It is not a stand-in. Not measured here: scheduled block ticks of an unknown block (`block_ticks` uses the same name codec; the example block never schedules one) and light data of the replaced position (it is recalculated by the game; not inspected). | analysis of the codec (design doc, section 5); not run |
| B8 | What does a vanilla client do with an unknown block-state id? | It **disconnects**: `Client disconnected with reason: Internal Exception: io.netty.handler.codec.DecoderException: Failed to decode packet 'clientbound/minecraft:block_update'` (the block-update packet carries the numeric state id 35723, which the client's `BLOCK_STATE_REGISTRY` lacks). Same class of result as an unknown item id (R6). Only `block_update` was run; a chunk-data packet with the id in a palette is expected to fail alike but was **not run**. The server's join gate (`arbor/registry`, now listing `block <id>` entries) removes clients without the mod anyway. | *run*: plain client, `scripts/client-steps-vanilla-block.sh` with `-Darbor.registry.grace-ticks=0` (hand-run) |
| B9 | Does the Arbor client draw it? | Yes. The same mod jar on the client registers the block in the client's own registries (same hook, same ids); the pack's `blockstates/marble.json` and `models/block/marble.json` give it a texture. Without a pack it would be the missing-model cube. `docs/media/registered-block.png` is the real client's screenshot; `check.sh` asserts the face colour. | *run*: `scripts/client-steps-registry.sh` |

**Decision.** The gate passed: removing the mod loses **the block itself and nothing else** (it becomes air), the
world loads, other blocks, containers and terrain are preserved, and nothing is regenerated. So a prototype was built
(`content().registerBlock`, experimental, `docs/hooks.md` "Registered blocks"). It is lossy, as registered items
were before 0.3.0 (R8): the registered block is deleted, not replaced by a stand-in. Registered items are now
saved as stand-ins (`docs/hooks.md`, "Lossless registered items"); blocks are not. A stand-in written on save (so
the block survives removal as, say, stone) would need `PalettedContainer` writing to substitute names; not built.
Limits of the prototype: one state per block, no block entities (a chest-like block needs a
`BlockEntityType`, whose id is on the wire and in chunk data), no custom shape, sound or light, no loot table (so
nothing drops in survival), no tags or recipes. Prefer virtual items/blocks (A0) when the content must survive removal.

## Verification notes

The `registries_open` hook and the subject-`NONE` convention (the hooked class as a class constant) are in
`docs/hooks.md`. `./check.sh` prints the proof lines.
