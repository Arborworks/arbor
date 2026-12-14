# Design: registries, blocks and items (Minecraft Java Edition 26.3)

Status: design; **phase 0 for items done, phase 1a (A0 virtual items) and phase 1b (A0 virtual blocks, `docs/hooks.md` "Virtual blocks") implemented, and registered items (A1, items only, server and client) implemented and proven in lane R** (`docs/registries-phase0.md`, "Phase 2-4"; blocks: experimental prototype, phase 0 measured) (`docs/registries-phase0.md`; blocks, 1b onward and the rest of phase 0 are not started). Target: the official, unmodified 26.3 jars loaded
through the Arbor agent (`docs/hooks.md`). Game claims were checked with `javap` on the 26.3 jars
unless marked **UNVERIFIED**. Class and method names only; no game code. Section 10 lists sources.

Goal: let a mod add blocks and items with the smallest possible risk to a world save. Breaking
saves is the owner's first fear, so the design is chosen to make a save safe **by construction**
rather than by a chain of rewrite hooks.

Scope of this document: **dedicated server only** (singleplayer and LAN share one JVM and one set
of registries; out of scope until the owner asks, question 3).

## 1. How 26.3 builds, bootstraps and freezes registries

**Bootstrap order.** `net.minecraft.server.Bootstrap.bootStrap()` (guarded by the static
`isBootstrapped`) runs `FireBlock.bootStrap`, `EntitySelectorOptions.bootStrap`,
`DispenseItemBehavior.bootStrap`, `CauldronInteractions.bootStrap`, **`BuiltInRegistries.bootStrap()`**,
`CreativeModeTabs.validate`, `LootContextParamSets.validate`, then `wrapStreams`.

**`BuiltInRegistries`** (`net.minecraft.core.registries`):
- The static initializer builds each registry with `registerSimple`, `registerDefaulted` or the
  `...WithIntrusiveHolders` variants, all ending in `internalRegister(ResourceKey, WritableRegistry,
  RegistryBootstrap)`. `BLOCK` and `ITEM` are `DefaultedRegistry` with default key `air` and intrusive
  holders.
- Content comes from each registry's `RegistryBootstrap.run(Registry)`; for `BLOCK`/`ITEM` it reads
  `Blocks.AIR` / `Items.AIR`, which triggers the static initializers of `Blocks` and `Items`, and
  those do the registering.
- `bootStrap()` = `createContents()`, then `freeze()`, then `validate(...)` per registry. `freeze()`
  freezes the registry of registries and each registry, and calls `bindBootstrappedTagsToEmpty`.

**Registering.** `Blocks.register(BlockItemId | ResourceKey, Function<Properties, Block>, Properties)`
(four **private** overloads, so an agent calls them by reflection or just uses the public
`Registry.register(Registry, ResourceKey, Object)`) sets `Properties.setId`, builds the block, and
registers it in `BuiltInRegistries.BLOCK`. `Items.registerBlock/registerItem` are the item side.
`net.minecraft.references.BlockItemId` is a record of a block key and an item key.

**Frozen means closed.** `MappedRegistry.validateWrite()` throws "Registry is already frozen".
`register(ResourceKey, T, RegistrationInfo)` rejects duplicate keys and values. `freeze()` sets
`unregisteredIntrusiveHolders` to null; `createIntrusiveHolder` then throws "This registry can't
create intrusive holders", and `Block`, `Item` (also `Fluid`, `EntityType`, `BlockEntityType`)
constructors reference it. So after the freeze a mod cannot even **construct** a `Block` or `Item`,
and before the freeze no game data pack is loaded yet: **no loaded registry object may be fetched
in the registration window**, only strings and builders.

**Block state ids.** `Block.BLOCK_STATE_REGISTRY` is an `IdMapper<BlockState>`; the last step of the
`Blocks` static initializer (a lambda run via `SolidDebugger.runAndDump`) calls `IdMapper.add` for
every state. A state id is therefore its position in registration order. `IdMapper` has
`add`, `addMapping`, `getId`, `byId` and no freeze: a block registered later must be appended by the
agent itself or its states have no id. Item ids are the registry index (`MappedRegistry.getId/byId`).
Mod entries would always be **appended after all vanilla ids, never inserted**.

**Layers.** `net.minecraft.server.RegistryLayer`: `STATIC`, `WORLD`, `DIMENSIONS`, `RELOADABLE`
(`createRegistryAccess()` returns a `LayeredRegistryAccess`). `STATIC` holds `BLOCK`, `ITEM` and the
other built-ins; data registries are loaded from data packs by `RegistryDataLoader`
(`WORLD_REGISTRIES`, `DIMENSION_REGISTRIES`, `RELOADABLE_REGISTRIES`, `SYNCHRONIZED_REGISTRIES`).

**Where real registration would have to happen.** After `createContents()` and before
`BuiltInRegistries.freeze()`: hook the entry of the private static `freeze()V` (an internal event
`registries_open`, exactly once; `Bootstrap.bootStrap` also runs for data-generator runs, so the
event must be idempotent). This is only needed for approach A1/B below, not for A0.

**Startup validation that mod entries must pass (phase-0 check).** `Bootstrap.getMissingTranslations`
walks `ATTRIBUTE`, `ENTITY_TYPE`, `MOB_EFFECT`, `ITEM`, `BLOCK`, `CUSTOM_STAT` (and game rules)
looking for missing language keys and `Bootstrap.validate` logs "Missing translations";
`CreativeModeTabs.validate` runs after the freeze. **UNVERIFIED:** whether either one throws or only
logs for a mod entry with no server-side lang key. Probe in phase 0.

## 2. What the server tells a client about registries

Verified in `ServerConfigurationPacketListenerImpl` and the packet classes:

1. **Configuration** queues `ConfigurationTask`s: `SynchronizeRegistriesTask` (built from the
   `KnownPack` list and the `LayeredRegistryAccess`), a code-of-conduct task, others. The server also
   sends `ClientboundCustomPayloadPacket` (brand), `ClientboundServerLinksPacket`,
   `ClientboundUpdateEnabledFeaturesPacket`.
2. `SynchronizeRegistriesTask.start` sends `ClientboundSelectKnownPacks` (`KnownPack` = namespace, id,
   version); after the answer, `RegistrySynchronization.packRegistries` sends one
   `ClientboundRegistryDataPacket(registryKey, List<PackedRegistryEntry>)` per registry. Entries from a
   pack both sides know go by key only.
3. Data registries that are synchronized (`RegistryDataLoader.SYNCHRONIZED_REGISTRIES`): biome, chat
   type, trim pattern/material, animal and sound variants, painting variant, dimension type, damage
   type, banner pattern, enchantment, jukebox song, instrument, dialog, world clock, timeline, decorated
   pot pattern, test environment/instance, block transformer, block state provider and a few more.
   **`BLOCK`, `ITEM` and every other `STATIC` registry are not synchronized**; they are assumed
   identical on both sides.
4. **Tags** (`ClientboundUpdateTagsPacket`): per registry key a `NetworkPayload` built by
   `TagNetworkSerialization.serializeTagsToNetwork`: tag `Identifier` to `IntList` of **numeric
   registry ids** of members.
5. Resource packs: `ClientboundResourcePackPushPacket` / `PopPacket`, `ServerboundResourcePackPacket`.
6. Custom channels: `ClientboundCustomPayloadPacket` / `ServerboundCustomPayloadPacket`, and at login
   `ClientboundCustomQueryPacket` / `ServerboundCustomQueryAnswerPacket`.

**Numeric ids on the wire** (this list is a start, not complete; the full scan is phase 0):
chunk palettes (`PalettedContainer.write`, built via `PalettedContainerFactory` over
`BLOCK_STATE_REGISTRY`); `ClientboundLevelChunkPacketData`, `ClientboundBlockUpdatePacket`,
`ClientboundSectionBlocksUpdatePacket`, `ClientboundAddTransientBlockPacket`, `BlockParticleOption`,
`EntityDataSerializers` (a block-state serializer for block displays and falling blocks); items through
`ItemStack.STREAM_CODEC` -> `ByteBufCodecs.holderRegistry(Registries.ITEM)` (the item index); the tag
payloads above; and, **UNVERIFIED** (not scanned yet), recipe-book and recipe-display packets, level
events carrying a block-state id, and every other `holderRegistry` / `registry` stream codec (sounds,
menus, advancements, command argument types). Nothing in the vanilla flow checks that id order matches.

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Server (arbor)
    Note over S: Bootstrap: Blocks/Items, (A1/B only: arbor registers), freeze
    C->>S: handshake + login
    S->>C: login custom query (handshake, B only; vanilla answer UNVERIFIED)
    Note over S,C: configuration
    S->>C: brand, server links, enabled features
    S->>C: select known packs / answer
    S->>C: registry data (data registries only)
    S->>C: resource pack push (optional)
    S->>C: update tags (member ids = BLOCK/ITEM indexes)
    C->>S: finish configuration
    Note over S,C: play
    S->>C: chunk palettes = block-state ids
    S->>C: container slots = ITEM index + component patch
    Note over S: A0: only vanilla ids ever reach the wire
```

## 3. Can a vanilla client join a server with a modded block or item?

Yes, with **approach A0 (registry-less virtual blocks and items)**. Not with real new entries, which
need an Arbor client (approach B, a separate project).

### A0: registry-less virtual blocks and items (recommended for v1)

Add **nothing** to `BLOCK` or `ITEM`. A "mod block" is an ordinary vanilla block state in the world
plus an identity record kept by Arbor; a "mod item" is an ordinary vanilla item stack with
components.

- **Blocks.** The world contains the stand-in (for example an emerald block). Arbor remembers
  "position P in dimension D is `mymod:ruby_block`" (section 6). Behaviour comes from the existing
  server hooks (`block_use`, `block_break`, `before_block_break`, see `docs/hooks.md`): the mod
  looks the position up and acts on it. Hardness, collision and sounds are those of the stand-in,
  because the game really has the stand-in there. The vanilla client predicts exactly what the
  server does, so there is no rubber-banding from a shape mismatch.
- **Items.** A vanilla `Item` plus a component patch: `custom_name` / `item_name`, `item_model` (an
  `Identifier` for a pack-provided item definition), `custom_model_data`, `max_stack_size`, and
  `custom_data` (an NBT bag holding the real identity). All of these exist in `DataComponents` (checked).
- **Why this is the safe default.** No numeric id, tag, recipe or particle ever refers to something
  the vanilla client lacks (the whole leak list in section 2 disappears), no registry is touched, no
  freeze window, no startup validation risk, and **every saved byte is a valid vanilla value**:
  `SerializableChunkData.write` and every `ItemStack` codec write only vanilla keys. Removing the mod
  leaves a vanilla world with stand-in blocks and renamed vanilla items.
- **Limits (v1).** No block entities, no new block states or shapes, no custom GUI, hardness and
  shape fixed by the stand-in, placing a mod block needs a mod hook (`block_use` on a mod item places
  the stand-in and records identity). Creative menus and `/give mymod:ruby` do not know mod
  entries; a mod provides its own command (client-side argument resolution of unknown ids is
  **UNVERIFIED** and moot for A0, since the id is not a registry entry).
- **Stand-in budget** (from the game's own `blocks.json` report, `--reports`): 1286 blocks, 35723
  states in total. A stand-in family gives its state count as visual variants, for example the three
  huge-mushroom blocks have 64 states each (192 states, six face booleans), `note_block` has 1350
  (`instrument`, `note`, `powered`), `barrier` 2. Stand-in states are *also reachable by normal
  gameplay and commands*, which is why the identity record, not the state, defines a mod block.
  Without the pack, a mod block simply looks like its stand-in.

### A1: real entries, server-side, with substitution on the wire (deferred)

Real `Block`/`Item` objects registered pre-freeze and mapped to vanilla ids when sent. Risks found by
javap: every wire encoder must be substituted (section 2 list, not yet complete), `Block.getId` alone
is **not** a safe single seam (it is also used by server logic, and encoders may call
`BLOCK_STATE_REGISTRY.getId` directly; a full caller scan is a phase-0 task), a per-connection encode
context is needed (a ThreadLocal around packet writes is fragile with Netty threads; prefer hooking
per-packet write bodies), the tags packet and recipe packets leak out-of-range ids unless filtered,
and **saves default to the mod's own name** (see section 5). A1 is acceptable only once phase 0
proves the substitution seams and the save seams. Until then it is not part of any promise.

### B: real entries on both sides (a separate project)

New entries with matching id order, and a handshake (login custom query with a registry hash),
need an agent on the **client** too: client mod list, client registration before the client's own
freeze, client resource-pack handling, client login handshake. That is a separate client-agent
project (the README says the client side is not yet launched for real), not a phase of this one.
It is out of scope until the owner chooses it.

## 4. Resource packs and data packs (official formats)

From the jars' `version.json` (26.3): `protocol_version` **777**; `pack_version`
`resource_major` **97**, `resource_minor` **1**, `data_major` **121**, `data_minor` **0**;
`world_version` 5023. The bundled data pack `data/minecraft/datapacks/trade_rebalance/pack.mcmeta` has a
`pack` object with `description`, `min_format` and `max_format` both 121, so a mod data pack declares 121.
A resource pack declares 97 (minor 1 allowed). **UNVERIFIED:** the resource-pack `pack.mcmeta` layout
(the client jar has no sample; the official wiki format page is an allowed source to check).

| Content | Pack | Path (checked against the jars) |
|---------|------|------|
| Item models | resource | `assets/<ns>/items/<name>.json` (client jar: 1658 under `assets/minecraft/items/`) |
| Block models/states | resource | `assets/<ns>/blockstates/<name>.json`, `assets/<ns>/models/...` |
| Textures, language | resource | `assets/<ns>/textures/...`, `assets/<ns>/lang/en_us.json` |
| Loot tables | data | `data/<ns>/loot_table/...` (singular, as in the jar) |
| Recipes | data | `data/<ns>/recipe/...` (singular) |
| Tags | data | `data/<ns>/tags/<registry>/<name>.json` |

For A0, a resource pack is **cosmetic only**: it gives mod items a model through `item_model`; a mod
block cannot get its own model (its state is the stand-in's), so blocks look like stand-ins, pack or
not. Data packs matter for recipes and loot that refer to vanilla items (a recipe result can carry
components; **UNVERIFIED** for `custom_data`-matching ingredients).

**Delivery.** Resource pack: `ClientboundResourcePackPushPacket` (URL plus hash); optional by
default (a *required* pack kicks decliners). Someone must host the file (question 4). Data pack
from a mod jar: needs a pack source added at load time; the hook (`PackRepository` sources) is
**not inspected yet and gates phase 1c**, so it is a phase-0 task.

## 5. World-safety risks and mitigations

**What the game does with an unknown entry** (verified from the codecs):
- `SerializableChunkData.parse` reads `block_states` through `PalettedContainerFactory
  .blockStatesContainerCodec()` with `DataResult.promotePartial` (logs) then `getOrThrow`. Names go
  through `BuiltInRegistries.BLOCK` `byNameCodec` (`referenceHolderWithLifecycle`), which reports an
  unknown key as an **error**; the `air` default applies to `getValue`, not to that codec. So an
  unknown block name is a decode failure for the section. `block_ticks` / `fluid_ticks` use
  `byNameCodec` too. **Measured (lane C, `docs/registries-phase0.md` "Phase 0 for blocks"):** the section is still read; the unknown entry becomes the default block (air), one ERROR line per section, nothing regenerated, other blocks and block entities kept; the next save makes the loss permanent.
- Items: `Item.CODEC` is `holderByNameCodec()` plus `validate`; an unknown name fails the stack
  codec. **UNVERIFIED:** how containers and player data treat one failed stack.
- Saves are by name, not numeric id. Numeric ids exist only on the wire.

**Write-side seams (the review's point 1).** If a real mod `Block` or `Item` existed (A1/B), the game
would save `mymod:...` by default. The write paths are many: chunk sections (`SerializableChunkData
.copyOf(ServerLevel, ChunkAccess)` then `write()`), block and fluid ticks, block entities
(`BlockEntity.saveWithId`, `saveWithFullMetadata`, `saveWithoutMetadata`, `saveCustomOnly`), and
every `ItemStack` codec (static final `CODEC`, `OPTIONAL_CODEC`, `MAP_CODEC` fields, used by
containers, item entities, frames, ender chest, player data, maps, structures). These are the seams
to name; none of them is proven interceptable, and rewriting `ItemStack`'s codec *fields* during
class initialization is not a small hook. **Therefore this design does not promise "removing the
mod leaves a vanilla world" for A1/B.** It promises it only for A0, where there is nothing to rewrite.

**A0 persistence: the identity record.**
- Storage: an Arbor file per dimension region, e.g. `arbor/<mod>/<dimension>/r.<x>.<z>.json`,
  *beside* the world folder content, written only by Arbor, never by editing a region file. Vanilla
  ignores it.
- Per-chunk binding: each chunk's records carry the chunk's `LastUpdate` value (a key `write()` is
  verified to emit) and the stand-in state expected at each position. On chunk load, a record is
  honoured only if the stand-in at that position matches **and** the stamp equals the chunk's. A
  mismatch means the chunk was restored, copied, edited by another tool or crashed between writes; the
  records are dropped for that chunk (and logged), never applied. The world itself is always valid,
  so the worst outcome is a mod block reverting to a plain stand-in block.
- Atomicity: records are written to a temp file and renamed, **after** the game's chunk save
  completes. A crash between the two leaves an older stamp, which the rule above turns into "drop".
  Identity is thereby self-healing, at the cost of occasionally losing a mod-block mark.
- Honest residue: a plain stand-in block and a mod block are the same bytes in the chunk. If a chunk is
  restored from an old backup while a stale record with a *matching* stamp and state exists, a plain
  block could be treated as a mod block. The stamp makes that very unlikely but not impossible; the
  impact is a vanilla block gaining mod behaviour, not data loss.
- Copying a world without `arbor/` turns every mod block into a plain stand-in (safe). Copying with it
  works. WorldEdit-style tools, `/clone` and structure blocks copy states, not records: copies are
  plain stand-ins (safe, documented limit).
- Items need no sidecar: identity lives in `custom_data` inside the vanilla stack, saved by vanilla.

**Other mitigations (all designs).**
1. **Manifest:** `arbor-manifest.json` in the world folder, written once per change, atomically (temp
   plus rename), listing mod ids, versions and (for A1/B) registry keys. Vanilla ignores it. No
   existing region file is ever rewritten by Arbor except by the game's own save.
2. **Refuse to start** when the manifest names a mod that is missing *and* the world holds entries that
   need it (A1/B only; A0 worlds never need it). On a headless server a refusal can become a restart
   loop under a supervisor: exit with a distinct non-zero code and a single clear log line.
3. **Backups:** before the first start whose mod set differs from the manifest, copy the world to
   `backups/<world>-pre-<timestamp>`, verified by size and file count; abort the start if it fails.
   Mandatory before any rewrite mitigation.
4. **Dry-run scan:** `--arbor-scan` walks region files read-only and lists keys missing from the live
   registries.
5. **Automated NBT rewrite** (fallback mapping applied to a chunk or stack `CompoundTag` before the
   codec runs, seam `SerializableChunkData.parse(LevelHeightAccessor, PalettedContainerFactory,
   CompoundTag)`) is the only mitigation that mutates data. It is **not part of v1**; question 6.
6. **No numeric ids in saves**, ever.

**Test rules (plan, not a question).** All measurement and removal tests run on a throwaway generated
world under a scratch folder, never an existing save. Required tests: a world saved with the mod
loaded by a plain vanilla server jar; mod removal after `kill -9` during a save; a world copied with
and without `arbor/`; a chunk restored from an older copy.

## 6. API sketch (interfaces only)

All in `api/` beside `Events` and `Commands`, reached from `ModContext`. No game types: positions
and stacks are api value types the bridge converts.

```java
record BlockRef(String dimension, int x, int y, int z) {}      // api-owned value type
record StackRef(String mod, String id, int count) {}           // what the mod sees of an item

interface VirtualContent {                                      // context.content()
    BlockHandle block(String id, BlockSpec spec);               // "<modid>:<name>"; modid must be this mod's
    ItemHandle  item(String id, ItemSpec spec);
}
interface BlockSpec {
    BlockSpec stand(String vanillaBlockId);                     // required; fixed shape/hardness come from it
    BlockSpec onUse(Consumer<BlockEvent> h);                    // same shape as Events.onBlockUse (cancellable use
                                                                // is a new hook if needed; hooks.md has block_use, not cancellable)
    BlockSpec onBreak(Consumer<BlockEvent> h);                  // Events.onBlockBreak / onBeforeBlockBreak
}
interface ItemSpec {
    ItemSpec stand(String vanillaItemId);                       // e.g. "minecraft:stick"
    ItemSpec name(String text);                                 // custom_name component
    ItemSpec model(String modelId);                             // item_model component
    ItemSpec maxStack(int n);
}
interface BlockHandle {
    String id();
    boolean isAt(BlockRef pos);                                 // consults the identity record
    void place(BlockRef pos);                                   // sets stand-in, writes identity
}
interface ItemHandle {
    String id();
    void give(String playerName, int count);                    // bridge builds the vanilla stack
    boolean matches(StackRef s);
}
```

Notes: `Events.onBlockUse(Consumer<BlockEvent>)` and `onBlockBreak` exist in the current API
(`api/.../Events.java`); the hook points are `block_use` and `block_break`/`before_block_break` in
`docs/hooks.md`, so the earlier "onUse reuses onBlockUse" reference is accurate for the event, but
use is **not cancellable today**. The earlier `sound(String)` idea is dropped: in the game
`BlockBehaviour$Properties.sound` takes a `SoundType` *object* (static fields such as `WOOD`, `EMPTY`),
not a registry name, and in A0 the sound is the stand-in's anyway. A1 would need a fixed table from
names to those static fields.

## 7. Phased plan

| Phase | Deliverable | Proof |
|-------|-------------|-------|
| 0 | Gating research, no feature code. Javap scans: all callers of `Block.getId`, `BLOCK_STATE_REGISTRY.getId`, `PalettedContainer.write`, every `holderRegistry` stream codec, recipe/level-event/particle packets. Probes on a throwaway world: vanilla client behaviour on an out-of-range block-state or item id; on an unanswered login custom query; chunk/container loading after an unknown key; whether `Bootstrap.validate` / `CreativeModeTabs.validate` throw for a mod entry without lang keys; the `PackRepository` source hook; a vanilla-client test that `item_model` renders a pack definition; whether vanilla tolerates an extra file/key beside the world | notes in `docs/hooks.md` |
| 1a | A0 items: `ItemHandle.give`, component patch, `item_model` | real server, vanilla bot, then a real vanilla client |
| 1b (done) | A0 blocks: `VirtualBlock.place` (the api names are `VirtualBlock`/`VirtualBlockSpec`, apart from the experimental `BlockHandle`), identity records (section 5), `block_use`/`block_break` dispatch | removal and kill -9 tests, copy tests (section 5 rules) |
| 1c | Resource pack push and mod data pack source | needs the phase-0 `PackRepository` result |
| 2 | Manifest, backups, `--arbor-scan` | scratch-world runs |
| later | A1 (real entries with substitution) only if phase-0 scans prove the encode and save seams; B is a separate client-agent project | separate design |

Excluded from phase 1: block entities (a mod block would need a `BlockEntityType`, whose id travels in
`ClientboundBlockEntityDataPacket` and chunk data), singleplayer/LAN, new shapes or states, custom GUI.
No phase touches a real save until the 1b tests pass on a scratch copy.

## 8. Questions for the owner

**Decided (owner, 2026-12-07 ~18:35): every recommendation below is accepted.** Phase 1 is A0
(registry-less virtual content); no block entities in v1; dedicated server only for phases 1-2; the
resource pack is served from an owner-hosted URL with its hash in config; about 200 virtual blocks
per stand-in family is enough for v1; no automated NBT rewrite of world data in v1 (refuse and
report only). Phase 0 (the javap scans and gating checks) is next; no code before it.

1. **First release shape.** A0 (registry-less virtual blocks and items; vanilla client works; every
   save stays vanilla) or push straight for real registry entries (A1/B)? *Recommend A0; real entries
   only after phase 0 proves the seams, and B only as a separate client project.*
2. **Block entities in v1.** Are mod blocks without block entities (no chests, furnaces, signs of their
   own) acceptable for v1? *Recommend yes; with block entities each mod block needs a real
   `BlockEntityType` and its own save path.*
3. **Singleplayer.** Dedicated server only, or singleplayer/LAN too? *Recommend dedicated only for
   phases 1-2; the integrated server shares registries and the client's agent story is not built.*
4. **Resource pack hosting.** Owner-hosted URL in config, or Arbor serves it over HTTP from the
   agent? *Recommend owner-hosted URL plus a hash in config; an HTTP server in the agent is new attack
   surface.*
5. **Stand-in budget.** The game gives 1286 blocks / 35723 states; a family such as the huge
   mushrooms offers 192 visual variants (note blocks 1350, all placeable by players). Is about 200
   distinct virtual blocks per stand-in family enough for v1? *Recommend yes; mod blocks are
   told apart by the identity record, not by state, so variants only matter for looks.*
6. **Automated rewriting.** Is any automated NBT rewrite of world data ever acceptable (a fallback
   mapping on load, after a verified backup), or must Arbor only ever refuse and report?
   *Recommend never in v1: A0 needs none; keep refuse-and-report plus the read-only `--arbor-scan`.*

## 9. Open items (summary)

Unverified in the doc: vanilla client on out-of-range ids and on an unanswered login query; callers of
`Block.getId` / `BLOCK_STATE_REGISTRY.getId` and the recipe/level-event/other id leaks; chunk and
inventory loading after an unknown key; whether the `Bootstrap` and `CreativeModeTabs` validation
throws; the resource-pack `pack.mcmeta` layout; `PackRepository` hook; pack `item_model` rendering;
`custom_data` recipe ingredients; whether vanilla ignores an extra `arbor/` folder (expected; not run).

## 10. Sources

- The official 26.3 jars, read with `javap -p` / `javap -c` (JDK 25.0.5.1): `BuiltInRegistries` (and
  `$RegistryBootstrap`), `Bootstrap` (`bootStrap`, `getMissingTranslations`, `validate`),
  `MappedRegistry`, `DefaultedMappedRegistry`, `Registry` (`byNameCodec`), `IdMapper`, `IdMap`,
  `Block`, `Blocks`, `Items`, `Item$Properties`, `BlockBehaviour$Properties` (`sound`), `SoundType`,
  `BlockItemId`, `RegistryLayer`, `RegistryDataLoader`, `RegistrySynchronization`,
  `ServerConfigurationPacketListenerImpl`, `SynchronizeRegistriesTask`, the `configuration` and `common`
  protocol packet lists, `ClientboundRegistryDataPacket`, `ClientboundUpdateTagsPacket`,
  `TagNetworkSerialization`, `KnownPack`, `ClientboundLevelChunkPacketData`, `PalettedContainer`,
  `PalettedContainerFactory`, `SerializableChunkData` (`parse`, `copyOf`, `write`), `BlockEntity` save
  methods, `ItemStack` and `Item` codecs, `DataComponents`, `BlockState`, `StateHolder`,
  `StateDefinition`, `ByteBufCodecs.holderRegistry`.
- The game's own data: `version.json`; the bundled datapack `pack.mcmeta`; file listings of
  `assets/minecraft/items` (1658 `.json`), `blockstates`, `lang`, `data/minecraft/loot_table`, `recipe`,
  `tags`; and the data generator report `blocks.json` (`--reports`, run on the bundler jar into a scratch
  folder; it is not a server and opens no port).
- Java SE docs for `java.lang.classfile` and `java.lang.instrument`; this repo's `README.md`,
  `docs/hooks.md`, `CLEANROOM.md` and `api/.../Events.java`.
- The model that wrote this has seen other loaders (Fabric, Forge, NeoForge, Quilt, Mixin, Bukkit,
  Paper) in training, as `CLEANROOM.md` states. None of their code or docs was opened, but the design
  cannot be claimed free of that background influence.
