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
