# Data mods: a mod with no code

A data mod is a folder (or a jar) holding one file, `arbor-mod.json`. It adds virtual items, crafting recipes,
simple commands and event rules, using only what the Java API already offers; there are no new game hooks. It loads
next to jar mods, shows up in `/arbor` and on the Mods screen, and a mistake in it skips that one mod with a readable
message, never the server.

```
mods/
  hello-arbor.jar          a code mod
  data-hello/              a data mod: a folder ...
    arbor-mod.json
  my-pack.jar              ... or a jar with arbor-mod.json at its root (no ArborMod class needed)
```

A complete example is [examples/data-mod-hello/arbor-mod.json](../examples/data-mod-hello/arbor-mod.json); it is
proven on the real 26.3 server by `scripts/run-test-server.sh`.

## Why one JSON file

- One file shows the whole mod, so a first mod is one copy-and-edit.
- JSON, because Arbor ships a small strict reader for it and adds no dependency (YAML and TOML would need a library
  or a larger hand-written parser). The reader follows RFC 8259: no comments, no trailing commas, no duplicate keys.
  An error names the line and column.
- The descriptor keys are the ones `arbor-mod.properties` has ([mod-metadata.md](mod-metadata.md)), so ids,
  versions, `depends` and `requires-arbor` mean the same thing, and data mods and code mods can depend on each other.

## Top level

| Key | Meaning |
|-----|---------|
| `id` | Required. `[a-z0-9_-]{1,64}`; the namespace of the mod's items and recipes (`<id>:<name>`). |
| `version`, `name`, `description` | As in `arbor-mod.properties`. |
| `authors` | A list of strings. |
| `requires-arbor` | The lowest Arbor version the mod needs. |
| `depends`, `optional-depends` | Lists of `"id"` or `"id>=1.2"`. |
| `items`, `recipes`, `commands`, `rules` | The content, below. Every section is optional. |

An unknown key anywhere is an error, so a typo (`"stand-inn"`) is caught instead of ignored.

## `items`

An object; each key is the item's name (`[a-z0-9_./-]{1,64}`), its id is `<mod id>:<name>`. The same fields as
`ItemSpec`:

| Key | Meaning |
|-----|---------|
| `stand-in` | Required. The game item the item really is, e.g. `minecraft:amethyst_shard`. |
| `name`, `custom-name` | Item name (`item_name`) or a name that overrides it (`custom_name`). |
| `model` | `item_model` id, e.g. a model from the mod's resource pack. |
| `lore` | A list of lines. |
| `max-stack` | 1 to 99. |
| `profile-texture` | A base64 textures value, for a player-head stand-in. |
| `food` | `nutrition` and `saturation` (required), `always-edible`, `drink`, `eat-seconds`, `remainder` (an item id), `effects`: a list of `{ "id", "seconds", "amplifier", "chance" }`. |

## `recipes`

An object keyed by recipe name; the id is `<mod id>:<name>`. Recipes go through `Content.recipe`, so they live in the
data pack `arbor/<mod id>`.

- `result`: the name of one of this mod's items, or a game id such as `minecraft:bread`. `count` is 1 to 99.
- Shaped: `pattern` (1 to 3 rows) and `key` (one character each to a game item or `#tag`).
- Shapeless: `ingredients`, a list of 1 to 9 game items or `#tags`.

Exactly one of `pattern` and `ingredients`. A virtual item cannot be an ingredient (a recipe matches an item type).

## `commands`

An object keyed by command name (`[a-z0-9_-]{1,32}`). Keys: `permission` (0 to 4, default 0), `aliases`, `reply`,
`give` (`{ "item", "count" }`: one of this mod's items or a game id). At least one of `reply` and `give`. `{player}`
in a text is the sender's name. `give` needs a player; the console is told so.

## `rules`

A list; each rule reacts to an event. Keys: `name` (used in the log line `rule <name> (<event>) fired for <player>`),
`on`, `message`, `give`, and for `block-break`: `block` (a block id), `dimension`, `cancel`.

| `on` | When | Extra keys |
|------|------|------------|
| `player-join` | A player joins. | none |
| `block-break` | Before a player breaks a block (`Events.onBeforeBlockBreak`). | `block`, `dimension` (both narrow the rule), `cancel: true` keeps the block |

A rule needs at least one of `cancel`, `message`, `give`. A cancelling rule coexists with other mods' listeners: all
of them run.

## Errors

The whole file is checked before anything loads, and every mistake (up to eight) is listed with the file and the JSON
path:

```
mod broken-data not loaded: broken-data/arbor-mod.json: $.items.dud.stand-in: required; $.items.dud.stand-inn: unknown key; ...
```

The mod is skipped exactly like a jar mod that fails to load: one log line, an entry in the Mods screen's
not-loaded list, other mods unaffected. A mod that names an undefined item (a recipe `result`, a `give`) is a
validation error, not a runtime surprise. Items are defined before recipes, so a recipe may use the mod's own items
as its result.

## Not in this slice

More events (chat, damage, item use), conditions beyond block and dimension, and a split layout
(`data/<kind>/<name>.json`) are possible later; the owner decides whether the one-file format should grow or split.
