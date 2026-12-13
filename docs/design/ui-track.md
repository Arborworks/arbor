# UI track: mods that reshape the client GUI

Status: design, nothing built. Game names below come from `javap` on the 26.3 client jar
(`/root/scratch/arbor-dl/client/client.jar`, the one `scripts/run-test-client.sh` runs). Anything not read
from the jars or the repo is marked **(unverified)**.

## Why

The vanilla UI is rigid, most of all for plugins and server-side add-ons: a server can open a chest or a
book, and nothing else. Arbor already runs on both sides, so a mod can do more: build real screens on the
client, let a server describe a screen without shipping code, draw custom things, and later change vanilla
screens and the HUD. The track is split (owner direction, 12-12):

| Step | Subject | Order |
|------|---------|-------|
| U1 | Declarative layout + widgets API on the client | first |
| U3 | Server-driven screens over the Arbor channel, with a vanilla-client fallback | first, right after U1a/U1b |
| U2 | Custom drawing (textures, items, entities, shapes) | after |
| U4 | Changing vanilla screens and the HUD | after |
| U5 | Themes | last |

The rules of the API stay: no game types in `api/`, new methods are `default` and throw
`UnsupportedOperationException("... needs Arbor 0.6.0 or later")` (the release number is the owner's call),
proofs run against the real 26.3 client.

## 1. What exists today

- `api/ModScreen` (immutable builder): title, `line`, `field`, `button`, `formButton`, `footerButton`,
  `footerFormButton`. Rows are a sealed `Row` (`Text`, `FieldRow`, `ButtonRow`); one centered column;
  `Client.openScreen(ModScreen)` / `closeScreen()` / `openModsScreen()`.
- `agent/ClientScreens`: builds screens by reflection (`Reflect.call/create`, no compile-time game types).
  `Screen` is abstract with a protected constructor, so `ScreenClassGenerator` (in `agent/src25`) writes a
  subclass `net.minecraft.client.gui.screens.ArborModScreen` at runtime, defined next to `Screen` with
  `MethodHandles.privateLookupIn(...).defineClass`. Its `init()` fires the internal `screen_init` hook, which
  calls `ClientScreens.init(screen)`; that rebuilds the widgets on every open and resize. Widgets used today:
  `StringWidget`, `Button` (via `Button.builder(Component, OnPress).bounds(..).build()` with a
  `java.lang.reflect.Proxy` for `OnPress`), `EditBox`, `LinearLayout.vertical()` inside
  `ScrollableLayout(Minecraft, Layout, maxHeight)` when the column is taller than the window. Field values are
  kept per screen in a `WeakHashMap` across resizes. `ScreenClassGenerator` is `src25` (needs JDK 25's class-file API).
- `ModsMenu` builds the Mods screen as an ordinary `ModScreen`; the Mods button is added to the title and pause
  screens by the internal hooks `title_screen_built` / `pause_screen_built`. PR #54 (Mods screen redesign, branch
  `arbor-client-ux`, lands before this work) keeps that shape and only adds colored lines (section codes), a
  `Mods (N) !` label, an "Open mods folder" button and a server toast; so the redesign is a pure `ModScreen` client and
  needs no special handling here.
- `api/HudCanvas` (text + `fill` + anchors) fed by the `hud_text` hook (before `extractChat`); `HudStack` keeps
  mods' lines from overlapping.
- `api/Network` + `agent/Networking`: channels `a/b` of `[a-z0-9_.-]`, `arbor/...` reserved, payloads are
  `DiscardedPayload`s with ids `arbor:<channel>/<session>-<n>`; limits 32767 bytes to the server, 1048576 to a
  client; `arbor/hello` handshake; `Network.hasArbor(player)`, `onPlayerReady`, `onServerReady`, and
  `sendToPlayer` returns false for vanilla players.
- `api/ClientEvents.registerConfigScreen(Supplier<ModScreen>)` and the auto-generated config screens
  (`ConfigScreens`).
- Not present: any server-side menu/inventory API (`Events.onContainerOpen` observes, nothing opens a menu), any
  texture/image API, any custom-drawing API.

## 2. U1: declarative UI tree

### 2.1 Shape of the API

A new package-level family in `api/`, all plain Java records/enums, no game types. The tree is data; the agent
turns it into game widgets. `Ui` is the entry point; everything is immutable, rebuilt by a `Supplier` on demand
(like `registerConfigScreen`), and live values live in a `UiState`, not in the nodes.

```java
public final class Ui {                         // factory methods; each returns an immutable Node
    // containers
    static Node column(Node... children);       // vertical stack
    static Node row(Node... children);          // horizontal stack
    static Node grid(int columns, Node... children);
    static Node scroll(Node child);             // vertical scroll, wheel + bar
    static Node tabs(Tab... tabs);              // Tab(String id, String title, Node content)
    static Node absolute(Placed... children);   // Placed(Node, int x, int y, int w, int h) in GUI pixels
    static Node frame(Node child);              // centers/fills, sizing parent
    // widgets
    static Node label(String text);
    static Node button(String id, String label);
    static Node textField(String id, String hint, String initial);
    static Node slider(String id, String label, double min, double max, double step, double initial);
    static Node toggle(String id, String label, boolean initial);
    static Node cycle(String id, String label, List<String> options, int initial);   // dropdown / cycle button
    static Node list(String id, List<ListItem> items, int selected);                  // selectable list
    static Node itemIcon(String itemId, int count);                                    // vanilla item icon
    static Node image(String path, int w, int h);                                      // PNG in the mod's jar
    static Node spacer(int w, int h);
}
```

Every node takes optional modifiers by chaining (`node.width(..)`, `.height(..)`, `.fill()`, `.grow(weight)`,
`.padding(..)`, `.tooltip(..)`, `.enabledIf(String stateKey)`, `.visibleIf(String stateKey)`). They return a copy.
Widget `id`s must be unique on a screen (the same rule `ModScreen.field` already has) and `[a-z0-9_.-]+`;
a duplicate throws `IllegalArgumentException` at build time.

State and events:

```java
public interface UiState {                      // values of the widgets, by id; also settable
    String text(String id);  double number(String id);  boolean flag(String id);
    int index(String id);    void set(String id, Object value);       // set refreshes the widget
    Map<String, String> snapshot();                                     // everything as strings (for forms)
}
public interface UiEvents {                     // set on the Screen description
    void onClick(String id, BiConsumer<Client, UiState> h);
    void onChange(String id, BiConsumer<Client, UiState> h);   // slider, toggle, cycle, text field, list selection
    void onClose(BiConsumer<Client, UiState> h);
}
public record UiScreen(String title, Node root, UiEvents events, ...) {  // built with UiScreen.builder(title)
}
```

`Client.openScreen(UiScreen)` is a new `default` method next to `openScreen(ModScreen)`. A running screen can be
changed through `Client.openScreen` returning a `UiHandle` (`state()`, `replaceRoot(Node)`, `close()`), which is
also what U3 uses for server updates. Callbacks run on the client thread, are wrapped like every mod callback (a
throw is logged and skipped), and must not block.

### 2.2 Mapping onto vanilla widgets (client-26.3, from javap)

All built by reflection like `ClientScreens` does today (`Reflect.call/create`, `Class.forName` through the
screen's loader), so `api/` and most of `agent/` have no game types.

| Node | Game class (26.3) | Notes |
|------|-------------------|-------|
| column / row | `layouts.LinearLayout.vertical()/horizontal()` + `spacing(int)`, `addChild(T, LayoutSettings)` | already used (vertical) |
| grid | `layouts.GridLayout` (`addChild(T, row, col)`, `rowSpacing/columnSpacing` **(method names unverified; javap showed `addChild(T,int,int[,LayoutSettings])`)**) | |
| scroll | `components.ScrollableLayout(Minecraft, Layout, int maxHeight)` | already used |
| frame / fill | `layouts.FrameLayout`, `layouts.EqualSpacingLayout`, `layouts.HeaderAndFooterLayout` | footer buttons today are done by hand; `HeaderAndFooterLayout` is the vanilla answer **(not yet read in detail)** |
| tabs | `components.tabs.TabManager`, `Tab` (abstract: `getTabTitle`, `visitChildren`, `doLayout(ScreenRectangle)`, `getLayout`), `TabNavigationBar`, `GridLayoutTab` | `Tab` is abstract: needs a generated subclass, same trick as the screen **(plan, unverified)**. Fallback if that is too heavy: tab strip built from `Button`s that swaps the visible subtree |
| absolute | widget `setX/setY/setWidth/setHeight` on `AbstractWidget` | what `place()` does today |
| label | `components.StringWidget(x,y,w,h,Component,Font)`; long text: `MultiLineTextWidget`, `FittingMultiLineTextWidget` | |
| button | `components.Button.builder(Component, OnPress).bounds(..)` | `OnPress` as a `Proxy`, already done |
| text field | `components.EditBox(Font,x,y,w,h,Component)`, `setValue`, `setResponder`, `setHint`, `setMaxLength` | already done (`setHint` seen in javap) |
| slider | `components.AbstractSliderButton(x,y,w,h,Component,double)`; abstract protected `updateMessage()` and `applyValue()`; protected field `value` (0..1) | needs a generated subclass that calls back into the agent (the `ArborModScreen` approach again) |
| toggle | `components.Checkbox.builder(Component, Font).selected(boolean).onValueChange(OnValueChange)`; `selected()`; or `CycleButton.booleanBuilder(onText, offText, initial)` | a plain class: no subclass needed |
| cycle / dropdown | `components.CycleButton.builder(Function<T,Component>, T initial).withValues(List<T>).create(x,y,w,h,Component, OnValueChange)`; `getValue/setValue` | vanilla has no true dropdown; a `cycle` renders as a CycleButton (click, wheel). A dropdown for long lists = `list` in a popup **(later, optional)** |
| selectable list | `components.ObjectSelectionList<E>(Minecraft,int,int,int,int)` (abstract, entries are `ObjectSelectionList$Entry`), `addEntry`, `replaceEntries`, `setSelected` | `Entry` is abstract: generated subclass for the entry and for the list **(plan, unverified)** |
| item icon | `components.ItemDisplayWidget(Minecraft,int,int,int,int,Component,ItemStack,boolean,boolean)` | the `ItemStack` from the item id: Arbor already builds stacks in `ItemAccess` |
| image | `components.ImageWidget.texture(x,y,Identifier,w,h)` / `.sprite(..)` | texture comes from section 2.3 |

Rule of thumb for implementation: a node becomes a small class in `agent/` (`UiBuilder` with one method per node
kind, one file per widget family), so a game rename touches one file. Generated subclasses (screen, slider,
list entry, tab) share one `GeneratedClasses` helper next to `ScreenClassGenerator`.

### 2.3 Images from the mod jar

`image("assets/arrow.png", w, h)` reads a PNG from the **client mod's own jar** (`ModContext` already gives the
jar; the loader would add `ModContext.resource(String)` returning bytes). The agent decodes it with
`com.mojang.blaze3d.platform.NativeImage` (read from bytes) **(read-from-stream method name unverified)**, wraps it
in a `DynamicTexture(Supplier<String>, NativeImage)`, and registers it with `TextureManager.register(Identifier,
AbstractTexture)` under `arbor:ui/<modid>/<hash>` (javap: `register`, `release`, `registerAndLoad` exist). Textures
are released when the screen closes and when the mod unloads. Limits: PNG only, at most 1024x1024 and 2 MiB
per image, 64 images per mod. Missing resource: a magenta 16x16 placeholder plus a log line (never throws into the
screen build).

### 2.4 Layout and sizing

Sizing model kept simple on purpose: each node has an intrinsic size (from the game widget), optional fixed
`width/height`, optional `fill()` (take the parent's cross axis) and `grow(weight)` (share the leftover main axis,
implemented by the agent computing widths and calling `setWidth`, since `LinearLayout` itself has no weights
**(verify)**). Everything rebuilds on `init(int,int)` (resize), as `ClientScreens` does, so the tree adapts to the window
and to the GUI scale. Text that does not fit is cut with an ellipsis (`Font.substrByWidth`-style helpers
**(name unverified)**), long label text wraps through `MultiLineTextWidget`.

### 2.5 `ModScreen` stays, as sugar

`ModScreen` keeps its API and its immutability; nothing that compiles today changes. Internally
`ModScreen.toUi()` (package-private to the agent, via a small adapter in `agent/`, so `api/` stays free of it)
maps:

- title -> `label` styled as a title at the top of a `column`;
- `Text` -> `label`; `FieldRow` -> `label` + `textField` (id kept); `ButtonRow` -> `button`;
- the rows -> `scroll(column(...))`; footer buttons -> a fixed footer below the scroll;
- a form button's callback gets `UiState.snapshot()` (the same `Map<String,String>` it gets now).

`ClientScreens.open(ModScreen)` is then reduced to `openUi(toUi(spec))`; the existing hand-placed code in
`ClientScreens.build/place/buildScrolling` is deleted once U1a proves identical screenshots for the Mods screen,
the auto config screen and the key/screens test (`client-steps-mods-screen.sh`, `-mods-scroll.sh`,
`-keys-screens.sh`). The generated config screens and the Mods menu are therefore the regression suite for
compatibility.

### 2.6 Focus, keyboard, narration

Using vanilla widgets gives tab focus, Escape to close, narration and the vanilla look for free. The wrapper adds:
Enter in a text field triggers the form's default button when one has `.defaultButton()` **(small, optional)**.

## 3. U3: server-driven screens

### 3.1 Goal and the line not to cross

A server mod calls one API; a player with Arbor sees a real screen (the U1 tree), a vanilla player sees a
fallback. The server **describes** screens (a data tree) and **reacts** to events; it never sends code, class
bytes, scripts, expressions, or URLs the client would fetch.

### 3.2 Server-side API (the one API written once)

```java
// in api/, no game types; Server-side only
public interface Screens {                         // reached through ModContext/Server (e.g. server.screens())
    ScreenSession open(Player player, UiScreen screen);   // same UiScreen as the client API
}
public interface ScreenSession {
    String id();
    void update(String widgetId, Object value);     // set a widget's value/visibility
    void replace(UiScreen screen);                  // new tree, same session
    void close();
}
```

`UiScreen` events are registered as `UiEvents` exactly as on the client, but here the lambda is
`(Player, UiState)` and runs **on the server**: the client sends an event message, the server runs the handler.
So the mod author writes the screen and the handlers once; where they run is the only difference.

`UiScreen.fallback(...)` lets the author tune the vanilla-client presentation (section 3.5); with none, a
default mapping applies.

### 3.3 Wire format

Two Arbor channels, because the traffic differs in direction and limits. Both names are `arbor/...` (reserved,
allowed for Arbor itself); the existing `Networking` constants pattern (`HELLO`, `REGISTRY`) is followed.

- `arbor/ui` server -> client: `open`, `update`, `replace`, `close`. Limit: 1 MiB (the game's limit), enforced
  tighter below.
- `arbor/uievent` client -> server: `click`, `change`, `submit`, `close`. Limit: 32 KiB (the game's limit).

Encoding: a compact binary format over `DataOutputStream`/`DataInputStream` (no JSON parser dependency, strict
bounds), little structure beyond:

```
header:  u8 version (1)  u8 kind  u32 sessionId  u32 seq
open:    string screenKey (mod id + name, for logs)  node tree
update:  u16 count, then { string widgetId, u8 prop, value }   prop = TEXT|VALUE|ENABLED|VISIBLE|ITEMS|SELECTED
replace: node tree
close:   (none)
node:    u8 type  (modifiers: u8 flags, optional sizes)  type-specific fields  [children: u16 count, node...]
event:   string widgetId, u8 kind, value (string|double|bool|int), plus on submit a map of every field (id -> string)
```

- **Versioning.** The first byte is the format version. The client announces the highest it supports in its
  hello (**decided in U3a:** `arbor/hello` is a bare comma-separated mod id list that old peers parse as such, so a
  `ui=` entry inside it would read as a mod id; the capability goes on its own channel `arbor/caps`, below); the
  server sends the highest both understand. An unknown node type inside a known version is an
  error that closes the screen on the client with a log line and a close event to the server (never a crash).
  New widget types bump the version; the server falls back to the fallback mapping for clients that do not know the version.
- **Size limits** (checked on both ends; the receiver discards and logs, the sender refuses and returns false):
  total message <= 256 KiB server -> client (well under the 1 MiB game limit), <= 8 KiB client -> server; node
  depth <= 12; nodes per screen <= 2000; string <= 4096 chars (text field values <= 256 as today);
  options per cycle/list <= 500; ids `[a-z0-9_.-]{1,64}`.
- **Ids.** `sessionId` is a server-assigned counter per player; every event repeats it. The server accepts an
  event only when the session exists, belongs to that player, and is still open; anything else is dropped and counted.
  Widget ids are validated against the last sent tree on the server (an event for an id that is not in the tree
  is dropped), so a modified client cannot invoke a handler that the screen never declared.
- **Callbacks.** Click, change and submit are events carrying the widget id (and value). The server runs the
  handler on the game thread. `change` events for sliders/text fields are debounced client-side (send on release /
  after 250 ms idle), and a screen can ask for submit-only (`UiEvents.onSubmitOnly`) so that nothing is sent until
  a button is pressed. `close` (Escape, `closeScreen`, disconnect) is sent once, and the session ends.
- **Updates to an open screen.** `update` changes values/visibility/items without resending the tree;
  `replace` swaps the tree and keeps matching field values. The client applies updates through the
  `UiHandle` of section 2.1. `seq` orders them; a lower `seq` than already applied is ignored.
- **Rate limits.** Server -> client: at most 20 messages per second and 1 MiB per second per player per mod, plus a
  cap of 1 open server screen per player (a new `open` replaces the old one, which gets a close event).
  Client -> server: the client sends at most 10 events per second per session; the server drops above 20 per
  second per player, and kicks after sustained abuse only if the server mod opts in (default: log and drop).
  The limits sit in one `UiLimits` class so a server config can only tighten them.

**U3a decisions (as built, `agent/.../UiWire.java`, `UiWireLimits.java`, `UiWireTest`):**

- **Negotiation.** After the server's `arbor/hello` arrives, an Arbor client sends `arbor/caps` = `ui=1` to the server;
  the server (only for a player that completed the hello) answers `arbor/caps` = `ui=<min(both)>` (`ui=0`: none) and
  remembers it per player; the client remembers the answer. A vanilla client never sends it; an old Arbor client never
  sends it (the server records version 0 for it); an old server ignores it (logs "nobody listens"). The hello itself is
  unchanged. A peer with version 0 is the signal to use the fallback mapping.
- **Header** is the 10 bytes `u8 version, u8 kind, u32 session, u32 seq` on both channels. Server kinds: 1 open,
  2 update, 3 replace, 4 close. Event kinds: 1 click, 2 change, 3 submit, 4 close. Strings are `u16 byte length` +
  strict UTF-8 (limits: 4096 characters, ids 64, field values 256).
- **Node** is `u8 type (ordinal+1: column, row, grid, scroll, tabs, tab, absolute, placed, frame, label, button,
  textField, slider, toggle, cycle, list, itemIcon, image, spacer)`, `u8 modifier flags` (width, height, grow, padding,
  tooltip, enabledIf, visibleIf; bit 7 reserved, must be 0) with the flagged values, type fields, then for containers
  `u16 child count` and the children. `tabs` holds only `tab` (id, title, one child); `absolute` holds only `placed`
  (x, y, one child); `scroll`, `frame`, `tab`, `placed` take exactly one child. A `list` is its labels plus a selected
  index (-1 for none); the doc's `ListItem` is not on the wire yet. Widget and tab ids are unique per tree. Slider
  numbers must be finite with min < max and min <= value <= max.
- **Update** is `u16 count` then `{string id, u8 prop (text, value, enabled, visible, items, selected), value}`;
  **event** is `string widgetId, value (u8 tag: none, string, double, bool, int)` and for submit `u16 count` of
  `{id, string}`.
- **Bounds** are enforced while reading (depth 12, 2000 nodes, 500 options, 500 updates, 256 submit fields, sizes up
  to 4096, 256 KiB to the client, 8 KiB to the server, no trailing bytes, no non-finite numbers, resource names are
  lower-case `ns:path` without `..` or `//`). Encoding decodes its own output and refuses anything that would not
  survive, so a sender cannot emit what a receiver refuses. A failure is a `WireException` with the reason; what a
  receiver does with it (close the screen and send a close event) is U3b.
- Nothing is public API in U3a: the codec is agent-internal, so there are no default methods to add and no new hook.

### 3.4 Security

- Servers describe, never ship code: the format has no scripting, no expressions, no class names, no reflection
  hooks. The client never evaluates anything the server sent beyond mapping node types to its own widget code.
- **Text:** `Component.literal` only (no translation keys the server picked, no `selector`/`nbt`
  components); legacy `§` color codes allowed (the Mods screen uses them), click/hover events in text are not
  honored, so a server cannot make a label run a command.
- **Images:** a server-driven screen may only name images that are already on the client: (a) vanilla
  textures/sprites by `Identifier` (`minecraft:...`), (b) images from a client mod's jar that declares itself a
  "ui library" for the server's mod id **(a mod-metadata field, to design in U3c)**, (c) the server's resource
  pack, which the client already downloaded and accepted (`TextureManager`/`ResourceManager` lookups). No URLs.
  A bounded upload (server sends a PNG on the channel) is a later option, off by default: <= 64 KiB, <= 256x256,
  max 8 per screen, PNG magic and size checked before `NativeImage` reads it, cached by hash, released on close; it needs
  the owner's call (see open questions) because it feeds the client decoder with untrusted bytes.
- **Items:** an item icon names an item id; an unknown id draws a barrier-like placeholder. No NBT/component payload.
- **Close and escape:** server screens cannot suppress Escape and always send a close event. Whether one may open over a screen
  the player is typing in is **open question 5**.
- A server screen shows a small unchangeable footer line "From server: <server name>" so a screen cannot pass as
  a vanilla screen (e.g. a fake login prompt). Text fields on server screens are never `password` type, and the
  client refuses to send field values until the player presses a button (no keylogging through `change`) unless
  the screen was built with explicit `liveChange`, which then still sends at most one value per 250 ms.
- The client ignores `arbor/ui` from a server that did not complete the hello, and never from another player.

### 3.5 Fallback for vanilla clients

`Network.hasArbor(player)` is false -> the same `UiScreen` is mapped to the best vanilla thing. Two mappers, chosen by shape:

1. **Chest GUI** (`net.minecraft.world.inventory.ChestMenu` with `MenuType` rows 1-6, `SimpleMenuProvider(MenuConstructor,
   Component)`, `SimpleContainer(int)`; server jar javap'd): buttons, toggles, cycle options and list entries
   become named items (title = label, lore = state), placed in reading order within 9 x 6 slots; sliders map to a
   row of items (e.g. 5 steps); text fields cannot exist in a chest, so a form with text fields uses the chat mapping
   instead (or an anvil prompt, **unverified, later**). Clicking a slot is the event; the screen's `UiEvents` handler runs as
   for an Arbor client. The menu subclass that intercepts `clicked(int, int, ClickType, Player)` is another generated
   class (`ChestMenu` is not final; the hook would be the same `defineClass` trick on the server side, **unverified**:
   needs a spike) and must cancel item pickups so nothing can be taken out.
   Needs a server-side agent piece that does not exist today: opening a custom menu for a player (the repo only has
   `Events.onContainerOpen`, which observes).
2. **Chat**: the tree becomes lines with clickable parts: `[Button]` uses a `run_command` click event on a hidden,
   per-session command `/arbor-ui <session> <widget> [value]` registered through the existing `CommandRegistry` (the
   command checks the session belongs to the sender; the id is unguessable per player). A text field becomes the
   command `/arbor-ui <session> <field> <text...>` that the line tells the player to run; `submit` is a `[Submit]` link.

The author can pass `fallback(FallbackMode.CHEST | CHAT | NONE)` per screen; default is CHEST when there are no text fields,
CHAT otherwise. A mod can check `hasArbor` and skip UI entirely.

### 3.6 How a mod uses it (sketch)

```java
UiScreen shop = UiScreen.builder("Shop")
    .root(Ui.column(
        Ui.label("Buy a pickaxe"),
        Ui.slider("qty", "Amount", 1, 16, 1, 1),
        Ui.button("buy", "Buy")))
    .events(e -> e.onClick("buy", (player, state) -> { buy(player, (int) state.number("qty")); }))
    .build();
server.screens().open(player, shop);   // an Arbor client gets the screen; a vanilla one a chest GUI
```

The client-side `UiEvents` and server-side use the same type, parameterised by who runs the handler.

### U2b entity spike report

`GuiGraphicsExtractor.entity(EntityRenderState, float, Vector3fc, Quaternionfc, Quaternionfc, int, int, int, int)` needs a render state, which
only the entity's renderer can build. The public static `InventoryScreen.extractEntityInInventoryFollowsMouse(extractor, x0, y0, x1, y1, scale,
yOffset, mouseX, mouseY, LivingEntity)` does that for any `LivingEntity` (it asks `Minecraft.getEntityRenderDispatcher().getRenderer(entity)` for
`createRenderState(entity, 1.0f)`, clears the shadow, calls `entity(...)`), so calling it by reflection is small and safe. **Shipped:** `UiCanvas.player`,
the local player only, a no-op outside a world. **Deferred:** other entities (needs a client-side entity or a server-sent description; a spawn
in the mod's hands is a safety question), and custom rotation (the game helper derives the angle from the mouse offset, so `lookX`/`lookY`
stand in for the mouse). The helper draws inside its own box, clipped by the same scissor as everything else.

## 4. U2, U4, U5 (sketches)

### U2: custom drawing

An `UiCanvas` interface like `HudCanvas` but richer, handed to a `canvas(w, h, painter)` node and to a new
`ClientEvents.onScreenDraw`: `fill`, `fillGradient`, `outline`, `text` (scale, shadow, wrap), `texture(id, x, y, w, h, u, v)`,
`item(itemId, x, y)`, `entity(...)`, `scissor`, `translate/scale` (the pose stack). Game side (javap): the drawing
class in 26.3 is `net.minecraft.client.gui.GuiGraphicsExtractor` (not the old `GuiGraphics`): `fill`,
`fillGradient`, `outline`, `text`, `centeredText`, `textWithWordWrap`, `blit(RenderPipeline, Identifier, x, y, u, v, w, h, ...)`,
`blitSprite`, `item(ItemStack, x, y)`, `fakeItem`, `entity(EntityRenderState, ..)`, `enableScissor/disableScissor`,
`pose()` (a `Matrix3x2fStack`, 2D). Notes: `blit` and `fill(RenderPipeline, ...)` take a `RenderPipeline` from
`com.mojang.renderpearl.api.pipeline`, so the agent needs to pick vanilla's GUI textured pipeline by reflection
(verified in U2a: `RenderPipelines.GUI_TEXTURED`, used with the 12-argument `blit`). Entities: `entity(...)` needs an `EntityRenderState`, which
is built by the entity renderer from a live entity **(a preview of a given entity type: unverified, likely only
the local player or a spawned client-side entity)**. Hooks needed: `HudCanvas`' `hud_text` point already exists
for the HUD; a new internal hook at `Screen.extractRenderState` end for screens (the screen subclass already calls into the agent, so for
mod screens no new hook; for vanilla screens, see U4). Safety: no raw GL/pipeline objects to mods; per-frame budget with
a counter of primitives (e.g. 2000) after which further draws are ignored with one log line.

### U4: changing vanilla screens and the HUD

The most fragile part, so narrow and additive first:

1. **Add widgets** to vanilla screens: already done for the Mods button via `title_screen_built` /
   `pause_screen_built`. Generalize: a `ScreenHooks` registry, `ClientEvents.onScreenBuilt(screenKind, consumer)` where
   `screenKind` is a stable Arbor name (`TITLE`, `PAUSE`, `OPTIONS`, `INVENTORY`, `CREATIVE_INVENTORY`, `CHAT`, ...) mapped by the agent
   to a game class per version; the mod gets a `ScreenEditor` (add a `Node` at an anchor, hide/move a named vanilla widget by its
   message key, never a game object). One hook per screen class, at the end of its `init()`.
2. **Hide/move vanilla widgets** by searching `Screen.children()` for widgets whose message `Component` has a known
   translation key (stable across versions far more than field names).
3. **HUD**: `Gui.extractRenderState(DeltaTracker, boolean, boolean)` is the entry. Per-element hooks (hotbar,
   crosshair, health, chat, sidebar) with `before` hooks that can cancel an element (like the cancellable server hooks) and
   a `HudCanvas` to replace it. Element method names inside `Gui` are not all known yet: the javap above only found
   `extractRenderState`; the others (private) need a reading pass before any promise **(unverified)**. Only the
   ones with a clean, single call site would be offered.
4. Out of scope until asked: replacing the inventory/container screens' slot layout and anything that touches
   `AbstractContainerMenu` sync (sync mismatches can desync the player).

### U5: themes

A theme is a data file (JSON in a mod jar or `config/arbor/themes/`): colors, button/panel textures (ninepatch sprite ids), font,
spacing. U1's widgets read a `Theme` for panels, titles and label colors; vanilla widgets keep vanilla sprites unless
the theme replaces sprite ids via the resource system (`blitSprite` takes sprite `Identifier`s, so a theme can
map `arbor:ui/button` -> a mod-jar texture). A player picks the theme in the Mods screen (config); a mod may suggest
a theme. It must not change what vanilla screens look like unless the player opts in (U4+U5).

## 5. Proof plan

Real-client proofs follow `scripts/client-steps-mods-scroll.sh` (sourced by `run-test-client.sh` with
`ARBOR_CLIENT_STEPS`, helpers `client_key`, `client_shot`, `wait_client`, `wait_for`; xdotool coordinates
for the 854x480 window at GUI scale 2 on Xvfb). One new client test mod in `examples/` or `test/` (a client-only
mod, "ui-demo") opens one screen per widget kind and logs every event (`ui-demo: click buy`, `ui-demo:
slider qty=7`), so each step script waits on exact log lines, not only screenshots.

| Script | Proves |
|--------|--------|
| `client-steps-ui-layout.sh` | column/row/grid/scroll/tabs/absolute screens screenshot at two window sizes; wheel scroll; tab click switches content (log line) |
| `client-steps-ui-label-button.sh` | `label`, `button`, `spacer`; click -> `ui-demo: click <id>` |
| `client-steps-ui-textfield.sh` | type into `textField` (xdotool type), `change` event, value kept across a window resize |
| `client-steps-ui-slider.sh` | drag slider handle with `xdotool mousedown/mousemove/mouseup`, log `slider qty=<n>`, keyboard arrows |
| `client-steps-ui-toggle-cycle.sh` | click toggle -> `flag=true`, cycle button cycles through options, wheel on cycle |
| `client-steps-ui-list.sh` | select list rows, log selected id, `replace` items updates the list |
| `client-steps-ui-icons-images.sh` | `itemIcon` (a stick and a test-resource-pack item) and `image` from the demo jar; magenta placeholder for a missing path |
| `client-steps-ui-compat.sh` | the existing `client-steps-mods-screen.sh`, `-mods-scroll.sh`, `-keys-screens.sh` unchanged still pass after `ModScreen` becomes sugar |
| `client-steps-ui-server-screen.sh` | a server mod (hello-arbor style) opens a screen to the real client; click -> server log `ui-server: click buy by ArborDev`; `update` changes a label; server `close()`; client Escape -> server `closed` line |
| `client-steps-ui-abuse.sh` | oversize/malformed/unknown-version messages are dropped with log lines (sent by a test client mod via raw `Network`), rate limit trips, and the client keeps running |

Server side, no real client needed (`scripts/join_bot.py`, the bot that already joins a real 26.3 server; vanilla = no
Arbor):

- **Chest fallback:** a bot (vanilla, no Arbor hello) joins; the test server mod opens the screen; the bot reads the
  `ClientboundOpenScreenPacket` + container contents (title, item names/lore) from its log, clicks a slot
  (`ServerboundContainerClickPacket`), and the server log shows `ui-server: click buy by <bot>`; a pickup
  attempt leaves the container unchanged **(bot support for container packets: unverified; `join_bot.py` has chat/events
  today, would be extended)**.
- **Chat fallback:** the bot receives the chat lines with click events (the bot logs system messages), sends the
  `/arbor-ui <session> buy` command, and the server runs the handler; a wrong session id from another bot is refused.
- **Security tests:** a second bot sends `/arbor-ui` for someone else's session (refused); an Arbor bot that sends
  event ids not in the tree (dropped); size limits (a unit test per decoder on malformed bytes, in
  `test/src/.../ModRobustnessTest.java` and a new `UiWireTest`): truncated, depth bomb, string over limit, unknown node
  type, wrong version, huge count.
- **Unit tests** (no game): the wire codec round-trip for every node type and update kind, `ModScreen.toUi()`
  mapping, id uniqueness, layout size math (`grow`), rate limiter.
- `check.sh` stays the umbrella: each step above that is a script gets listed there with its `PASS` line, as the existing
  client steps are.

## 6. Milestones (PR-sized)

| PR | Content | Proof |
|----|---------|-------|
| **U1a** | `Ui`, `Node`, `UiState`, `UiEvents`, `UiScreen` in `api/` (defaults throw); agent `UiBuilder` for `column/row/scroll/absolute`, `label`, `button`, `textField`, `spacer`; `Client.openScreen(UiScreen)`; `ModScreen` reimplemented over it; CHANGELOG + `docs/hooks.md` rows (no new hook) | unit tests (id rules, mapping, state); `client-steps-ui-layout.sh`, `-label-button.sh`, `-textfield.sh`, `-compat.sh` (old three scripts unchanged); `check.sh` PASS |
| **U1b** | `slider`, `toggle`, `cycle` (generated slider subclass; `Checkbox`, `CycleButton` direct), `grid`, `tabs`, `list`, `itemIcon`; `GeneratedClasses` helper | `-slider.sh`, `-toggle-cycle.sh`, `-list.sh`, `-layout.sh` (tabs/grid) |
| **U1c (done)** | `image` from the mod jar (`ModContext.resource`, `DynamicTexture` registry, limits, release on close); `.tooltip`, `.enabledIf/visibleIf` | `client-steps-ui-images.sh` (pixels, tooltip, enabledIf, texture release), unit tests of limits |
| **U3a** | Wire codec (`UiWire`) + `UiLimits` + hello `ui` version negotiation, with codec unit tests and fuzz-style malformed-input tests; no screens yet | `UiWireTest`, `ModRobustnessTest` rows, `check.sh` PASS |
| **U3b** | Server `Screens`/`ScreenSession`, client receiver (`arbor/ui`) opening a `UiScreen` via U1, events back on `arbor/uievent`, session/rate checks, `update`/`replace`/`close` | `client-steps-server-screen.sh`, `ServerScreensTest`, forged events in `run-test-server.sh` (**done**) |
| **U3c** | Chat fallback (`/arbor-ui`, clickable lines) | bot chat test; wrong-session refusal |
| **U3d** | Chest fallback (server menu API spike first: how a mod opens a `ChestMenu` and intercepts clicks; then the mapper) | bot container test; pickup refused |
| **U3e** (optional) | Images in server screens: pack/vanilla ids first; bounded upload only after the owner agrees | `-abuse.sh` image cases |
| **U2a** | `UiCanvas` + `canvas` node + `onScreenDraw`: fill/outline/text/texture/item | `client-steps-ui-canvas.sh` screenshots; budget test |
| **U2b** | `entity` drawing (spike) and scissor/pose | **done (scissor, pose, nested clips, item scale, local player):** `client-steps-ui-canvas.sh` pixel-checks clipping; `CanvasPoseChecks`; spike report below |
| **U4a** (done) | `onScreenBuilt(kind, ...)` generalizing the Mods button hooks; add widget to TITLE/PAUSE/OPTIONS | script per screen; hook rows verified by `TransformCheck` |
| **U4b** | Hide/move vanilla widgets by message key; HUD element hooks (single-call-site ones only) | scripts; `TransformCheck` |
| **U5a** | Theme file + panel/label/button sprites for U1 widgets; a Mods screen picker | screenshots of two themes; unit tests of the parser |

U1a, U1b and U3a can be developed in parallel branches (U3a has no dependency on screens); U3b needs U1a. U1/U3 run
alongside the A9-A11 API work and touch `Networking`/hello, so the hello-version change (U3a) is coordinated with
whoever edits `Networking` next.

## 7. Risks

- **Reflection against an unstable client.** Every widget is reached by name through the 26.3 client. A 26.4 rename breaks the
  affected file only, if each widget family stays in its own class and a `check.sh` stage builds every node kind on the real
  client (the proof scripts do that), so a new game version fails loudly at the check, not silently for players. This
  is the existing posture (`HookTables` refuse unknown versions).
- **Generated subclasses** (screen, slider, selection-list entry, tab, chest menu): each depends on the abstract
  methods' exact signatures (`updateMessage()`, `applyValue()` for sliders were seen in javap). A change turns into a
  `defineClass`/verify error at first use; a log line and a degrade (e.g. a `CycleButton` instead of a slider) is the
  planned reaction.
- **Rendering API drift (U2):** the 26.x drawing layer is new (`GuiGraphicsExtractor`, `RenderPipeline` from `renderpearl`); it
  already changed once in this project's lifetime **(unverified, from class names only)**. U2 should stay behind a thin interface.
- **U4 is the most fragile:** it edits vanilla screens whose layout other mods and updates change; hide/move by translation
  key helps but can still miss. It ships as opt-in additions, with per-screen kill switches (a config list of disabled hooks, as the crash-bisect
  kill switches elsewhere in the project), and no promise for screens whose structure changes.
- **Security (U3):** the biggest exposure is untrusted data reaching widget code and images reaching the PNG decoder.
  Mitigated by a data-only format, hard limits, id validation, no URLs; the optional upload is gated on the owner.
- **Fake screens:** a server-described screen could imitate a vanilla prompt. Mitigation: fixed "From server" footer,
  no password type, no live key capture by default.
- **Vanilla desync (chest fallback):** custom menu click handling must always sync the carried stack and slots back
  (cancel the click and resend); a spike must show it holds on the real server before U3d is merged.
- **Performance:** the tree rebuilds on resize only; updates patch widgets; per-frame work stays vanilla's.
- **Scope creep:** the tree is intentionally not a general UI framework (no animation, no custom focus order, no rich text).

## 8. Open questions for the owner

**Decided (owner, 2026-12-12):**

- Q1: separate `Ui.*` + `UiScreen`; `ModScreen` stays as sugar over the tree.
- Q2/Q5: any server mod may open a screen once the hello completes, but only when the player has no screen open
  (or the open screen is another Arbor screen); never over chat or a focused text field.
- Q3: images are limited to vanilla ids, the accepted server resource pack and client-mod-jar images; no PNG upload
  (U3e is dropped).
- Q4: chat fallback (U3c) first; chest (U3d) after the server-menu spike.

Still open:

1. **Naming/entry point:** is `Ui.*` + `UiScreen` right, or should the declarative tree live inside `ModScreen` itself (one concept, bigger class)?
2. **Server screens: who may open them?** Allow any server mod, or only when the player accepted the server's Arbor handshake
   once (a one-time prompt "this server can show custom screens")? Default proposed: allowed once the hello completes.
3. **Images:** are vanilla ids + the accepted server resource pack + client-mod-jar images enough, or is the bounded upload (<= 64 KiB PNG) wanted despite the decoder exposure?
4. **Fallback default:** chest GUI first (needs a server-side menu piece Arbor does not have) or chat first (cheaper, shippable earlier, worse UX)? The plan above orders chat (U3c) before chest (U3d).
5. **Open over a typing player:** may a server open a screen while the player has a vanilla text field or chat open, or only from the world (no screen)? Safer default: only when no screen is open, or the current screen is another Arbor screen.
6. **Tabs:** is a generated `Tab` subclass worth it, or is a button-strip tab bar good enough for v1?
7. **Dropdown:** accept `cycle` + a `list` popup instead of a true dropdown (vanilla has none)?
8. **U4 appetite:** which vanilla screens/HUD elements matter first (inventory, options, HUD hotbar/health)? That decides which hooks are researched.
9. **Order after U1/U3:** U2 then U4 then U5 as agreed, or swap U5 earlier for visible polish on the new screens?
10. **Release number** for the `default` methods' "needs Arbor X" message.
