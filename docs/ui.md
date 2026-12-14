# Declarative UI tree (U1a, U1b, U1c)

`Client.openScreen(UiScreen)` opens a screen described as a tree of nodes. The agent builds the real client widgets
and layouts from the tree, so a mod never touches game types. It needs Arbor 0.7.0 or later; on an older Arbor the
default method throws `UnsupportedOperationException("... needs Arbor 0.7.0 or later")`. `ModScreen` is unchanged and
keeps working.

```java
UiScreen screen = UiScreen.builder("UI tree demo")
    .root(Ui.column(
        Ui.row(Ui.label("Name:"), Ui.textField("name", "type here", "").width(120)),
        Ui.grid(3, Ui.button("a1", "A1").width(60), Ui.button("a2", "A2").width(60), Ui.button("a3", "A3").width(60)),
        Ui.button("close", "Close")))
    .onChange("name", (client, state) -> log.info("name=" + state.text("name")))
    .onClick("close", (client, state) -> client.closeScreen())
    .build();
client.openScreen(screen);
```

| Node | Becomes (26.3) |
| --- | --- |
| `Ui.column`, `Ui.row` | vertical or horizontal `LinearLayout`, 4 px spacing, children centred |
| `Ui.grid(columns, ...)` | `GridLayout`, children filled row by row |
| `Ui.frame(child)` | `FrameLayout` |
| `Ui.label(text)` | `StringWidget` |
| `Ui.button(id, label)` | `Button`; `onClick(id, ...)` runs on the client thread |
| `Ui.textField(id, hint, initial)` | `EditBox`; `onChange(id, ...)` runs on each edit |
| `Ui.spacer(w, h)` | `SpacerElement` |
| `Ui.slider(id, label, min, max, step, initial)` | a generated `AbstractSliderButton` subclass; shows `label: value`, snaps to `min + n * step`; `onChange(id, ...)` runs when the snapped value changes |
| `Ui.toggle(id, label, initial)` | `Checkbox`; `onChange(id, ...)` on each tick or untick |
| `Ui.cycle(id, label, options, initial)` | `CycleButton` (shows `label: option`, wraps around); `onChange(id, ...)` |
| `Ui.list(id, rows, selected)` | a column of one `Button` per row; the selected row is marked `>` in yellow; `onChange(id, ...)` |
| `Ui.tabs(id, tabs...)` | a strip of tab buttons (the selected one greyed out) above the selected tab's content; `onChange(id, ...)` |
| `Ui.itemIcon(itemId, count)` | `ItemDisplayWidget` of a vanilla item (a barrier for an unknown id) |

`width(int)` and `height(int)` return a sized copy of a node. A tree taller than the window scrolls. The screen is
rebuilt when the window is resized; field values are kept in `UiState` and restored.

`UiHandle` (returned by `openScreen`) gives `state()`, `replaceRoot(Node)` and `close()`.

Widget values live in `UiState`: `text(id)` always returns the value as text (slider: `7` or `2.5`, toggle: `true` or
`false`, cycle: the option, list: the selected row id or an empty string, tabs: the selected tab id); `number(id)`,
`flag(id)` and `index(id)` read it typed; `setNumber`, `setFlag`, `setIndex` and `set` (text fields and tabs/list by
key) change it from code, fire `onChange` and rebuild the screen. These U1b methods, and the widgets, need Arbor 0.7.0
or later (`UnsupportedOperationException` otherwise). `Ui.tabs(id, Tab...)` takes a `Tab(id, title, content)` per tab;
tab ids are widget ids and must be unique; the first tab starts selected. `Ui.list` rows are `ListItem(id, text)`
with ids unique inside the list; the list grows the screen (the whole screen scrolls) instead of scrolling by itself.
Tabs and lists are built from plain buttons, not the game's `TabNavigationBar` and `ObjectSelectionList`. Sliders react
to the mouse (click, drag); keyboard arrows are not promised for coarse steps.

Limits (checked when the screen is built; a bad tree throws `IllegalArgumentException`): depth 12, 2000 nodes, text
4096 characters, field value 256 characters, grid 1 to 16 columns, ids `[a-z0-9_.-]{1,64}` and unique, 256 options or rows per cycle or list, 16 tabs, item ids
`namespace:path`, icon counts 1 to 99. A handler that
throws is logged, not propagated.

### Images, tooltips and conditions (U1c)

| Call | What it does |
| --- | --- |
| `Ui.image(ctx, "path/in/your/jar.png", w, h)` | A PNG from your mod jar (`ModContext.resource`), drawn `w` x `h` GUI pixels. Needs Arbor 0.7.0 or later. |
| `Ui.image("minecraft:textures/...png", w, h)` | A texture the game already has (a vanilla texture or the accepted resource pack). Not scaled. |
| `.tooltip("text")` | Hover text on any node. |
| `.enabledIf("flag")` / `.visibleIf("!flag")` | The widget is greyed out (or hidden) while the named toggle or flag is false. `!` negates. A hidden widget keeps its layout space. |

Only vanilla, the accepted resource pack and your own jar are image sources; nothing is downloaded. Limits: 512 px per
side, 256 KiB per image, 16 images per screen, 64 live textures in total. A missing, oversized or unreadable image shows
a magenta checker placeholder and is logged once. Textures are released when the screen closes (`screen_removed`).
In the example client mod, key **Z** opens a screen with an image, a tooltip and a button that is enabled by a toggle
(`docs/media/ui-images-tooltips.png`). Proof: `scripts/client-steps-ui-images.sh`.

Not yet: `onClose`, native tab and list widgets, server-driven screens (U3).
Not in U1a: `onClose`, sliders, toggles, cycle buttons, tabs, lists, images.

![UI demo screen](media/ui-demo-screen.png)
![After clicking a grid button](media/ui-demo-clicked.png)
![Shop tab: item icons and a list](media/ui-list-icons.png)
![Slider](media/ui-slider.png)
![Toggle and cycle button](media/ui-toggle-cycle.png)

The demo is the `ui-demo` key (default `U`) in the example client mod; `scripts/client-steps-ui-layout.sh` opens it on a
real client, types in the field, clicks buttons and checks the events.

## Buttons on vanilla screens (U4a)

`ClientEvents.onScreenBuilt(kind, listener)` runs the listener each time the title, pause or options screen is built
(`ScreenKind.TITLE`, `PAUSE`, `OPTIONS`). The listener gets a `ScreenBuildContext`:

```java
context.clientEvents().onScreenBuilt(ScreenKind.PAUSE, build ->
    build.addButton("UI demo", ScreenBuildContext.Corner.BOTTOM_RIGHT, 70, c -> c.openScreen(myScreen)));
```

`addButton` starts 4 GUI pixels from the chosen corner and slides the button along the edge past any vanilla widget it
would overlap, so it never covers a vanilla button. It returns false when there is no free spot. Width is clamped to
20..200; height is 20. The Arbor Mods button on the title and pause screens is added through the same path. A listener
that throws is reported as a mod failure and does not stop the screen from building. On an older Arbor the call throws
"needs Arbor 0.7.0 or later". Only buttons are supported; Ui nodes cannot be added to vanilla screens yet.

`check.sh` logs every widget rectangle of each hooked screen and `scripts/client-steps-screen-hooks.sh` checks that the
button exists, is clickable and overlaps nothing.

![Pause screen with the UI demo button](media/ui-screen-hooks-pause.png)
![Title screen with the UI demo button](media/ui-screen-hooks-title.png)

The widgets demo is the `ui-widgets` key (default `I`); `scripts/client-steps-ui-list.sh`, `-ui-slider.sh` and
`-ui-toggle-cycle.sh` drive it on a real client and wait for the `ui-demo: ...` log lines.
## Canvas (U2a)

`Ui.canvas(width, height, painter)` is a node that reserves `width` x `height` GUI pixels in the layout. Each frame,
after the widgets, the painter is called with a `UiCanvas` whose origin is the top-left of that rectangle:

| Call | Draws |
|---|---|
| `fill(x, y, w, h, argb)`, `fillGradient(x, y, w, h, topArgb, bottomArgb)`, `outline(x, y, w, h, argb)` | rectangles (alpha 0 is drawn opaque) |
| `text(text, x, y, argb, shadow, scale)`, `textWrapped(text, x, y, maxWidth, argb, shadow)`, `wrap`, `textWidth`, `lineHeight` | text; scale is above 0 and at most 16 |
| `texture(id, x, y, w, h, u, v, regionW, regionH, texW, texH)` | a region of a texture, e.g. `minecraft:textures/block/stone.png` or `mymod:textures/gui/panel.png` (the full path, in vanilla assets or the mod jar) |
| `item(itemId, x, y)` | a 16x16 item icon, e.g. `minecraft:diamond`; unknown ids are skipped with one log line |

Mods never see game types, GL state or a `RenderPipeline`. A screen draws at most `UiCanvas.MAX_PRIMITIVES` (2000)
primitives per frame; the rest are ignored and one line is logged. A painter that throws is logged once and skipped.
Drawing is **clipped** to the canvas rectangle (the game's scissor), so an oversized draw cannot spill onto the rest of the screen.
`ClientEvents.onScreenDraw(painter)` runs a painter over the whole screen (origin at the top-left) for any screen Arbor
made. On a version without these, both throw `UnsupportedOperationException` ("needs Arbor 0.7.0 or later").

Game side (checked with `javap` on the 26.3 client jar): textured blits use `GuiGraphicsExtractor.blit(RenderPipeline,
Identifier, x, y, u, v, w, h, regionW, regionH, texW, texH)` with `net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED`
(a public static final `com.mojang.renderpearl.api.pipeline.RenderPipeline`); other constants there (`GUI`, `GUI_TEXT`,
`GUI_TEXTURED_PREMULTIPLIED_ALPHA`, ...) are not used. The generated screen class overrides `extractRenderState` and fires the
internal `screen_draw` hook after the widgets.

![Canvas demo](media/ui-canvas.png)

### Pose, clip regions and the player model (U2b)

| call | effect |
|---|---|
| `push()` / `pop()` | save / restore the pose; at most `UiCanvas.MAX_POSE_DEPTH` (12) levels |
| `translate(dx, dy)`, `scale(sx, sy)`, `rotate(degrees)` | change the pose until the matching `pop()`; each factor of `scale` is within 1/16 and 16, the combined scale at most 64x either way; values must be finite |
| `pushClip(x, y, w, h)` / `popClip()` | a nested clip region in the current pose, intersected with the canvas rectangle and any outer clip; at most 8 levels. A rotated region clips to its bounding box |
| `item(itemId, x, y, scale)` | an item icon at a scale (16x16 times `scale`) |
| `player(x, y, w, h, scale, lookX, lookY)` | the local player's model in that box, turned toward the offsets (`lookX`, `lookY`), like the inventory screen; nothing outside a world. The model ignores `translate`/`scale`/`rotate` (the game draws entities in screen space): `x`, `y` are canvas coordinates only |

A painter that leaves a `push` or `pushClip` open has it closed for it after it returns, with one log line; a `pop` without a
`push` is ignored with one log line. Limits are enforced by throwing into the painter, which is logged once. Pose calls
do not count towards the 2000-primitive budget. Only the local player can be drawn; other entities need a render state the
agent cannot build safely yet (see the U2b spike in docs/design/ui-track.md).

![Canvas pose demo](media/ui-canvas-pose.png)

The **Pose** button of the demo opens this screen: two nested clips (an oversized magenta fill shows only inside both), a rotated
square, items at scales 3 and 2, and the player model.

The demo is the `canvas-demo` key (default `V`) in the example client mod; `scripts/client-steps-ui-canvas.sh` opens it on a
real client and takes the screenshot above.

## Minimap core: world view, images and server policy (Arbor 0.7.0)

`Client.world()` gives a read-only view of the surface around the player and `HudCanvas.image(argb, w, h, x, y, scale)`
draws pixels, so a mod can draw a small map in `ClientEvents.onHudText`. Images are limited to 256x256 and 4 slots per mod.

A server decides whether such a feature may run. `Network.setFeaturePolicy("minimap", "off")` (or a
`minimap=off` line in the server's `config/arbor-policies.properties`; the API overrides the file) sets a policy that every
Arbor client receives; `Client.serverPolicy("minimap")` returns it (empty when the server said nothing, for example on a
vanilla or older server). Values are `[a-z0-9_.-]{1,24}`; the convention for `minimap` is `off` or `surface`. A client mod
should obey the policy and show the player why the feature is off, as the example client mod does ("minimap disabled by server").
The policy is advice enforced by the mod, not by the game: it works because the mod honours it.

![Corner map from Client.world()](media/ui-minimap-core.png)

## Server-driven screens (U3b)

A server mod can open a screen on one player's client with `Player.openScreen(UiScreen, ScreenEvents)`. The tree is the
same `UiScreen` a client mod builds; the agent sends it on the `arbor/ui` channel and the client shows it with the U1
builder. The player's actions come back as events on `arbor/uievent`. A server screen can use columns, rows, grids, frames, labels,
buttons, text fields and spacers; a tree with a client-only widget (slider, toggle, cycle, list, tabs, item icon,
image, canvas) is not sent: `openScreen` gives `REFUSED` and `replace` returns false, and the agent logs why.

```java
ScreenSession screen = player.openScreen(
        UiScreen.builder("Hello from the server")
                .root(Ui.column(Ui.textField("name", "", "Your name"), Ui.button("hello", "Say hello")))
                .build(),
        new ScreenEvents() {
            @Override public void onSubmit(ScreenSession s, String id, Map<String, String> fields) {
                player.sendMessage("Hello, " + fields.get("name") + "!");
                s.close();
            }
        });
if (!screen.isOpen()) {
    player.sendMessage("This needs Arbor on your client (" + screen.status() + ").");
}
```

`ScreenSession.status()` is `OPEN`, `CLOSED`, or why the screen did not open: `NO_ARBOR` (vanilla client, or no hello
yet), `NO_UI_SUPPORT` (Arbor client without server screens), `REFUSED` (too big, or a client-only widget), `RATE_LIMITED`. Nothing is shown and nothing
crashes in those cases; a chat fallback is a later step (U3c).

- **Events.** `ScreenEvents` has `onClick(session, buttonId)`, `onSubmit(session, buttonId, fields)` (a button press on
  a screen with text fields carries every field's text; without fields it is a click), `onChange` and `onClose`.
  `onClose` runs when the player closes the screen or leaves, not for the mod's own `close()`.
- **Changing the screen.** `setText(fieldId, text)` sets a text field's text, `replace(UiScreen)` swaps the whole tree
  (labels have no id on the wire, so changing a label means replacing), `close()` closes it. This client only applies
  text updates of text fields; other update properties are ignored.
- **When a screen opens.** Only after the Arbor hello, and only when no screen is open on the client or the open one is
  an Arbor screen. At most one server screen is open per player; opening another closes the older one (`onClose`).
- **What the server checks.** Every event is dropped, with one throttled log line, when the session is unknown or
  closed, the sequence number is not increasing, the message is over 8 KiB or not decodable, the widget is not a
  button (or field) of the screen, the player sends more than 20 events a second, or the player never said hello.
  Field values are clamped to 256 characters. The client closes its screen and sends a close event when a message
  from the server does not decode.
- **Compatibility.** `openScreen` is a default method: on an older Arbor it throws `UnsupportedOperationException`
  ("needs Arbor 0.7.0 or later").

![A server screen on a real client, after Say hello](media/ui-server-screen.png)

### How server screens fit and open (real client)

These shots come from the real 26.3 client with the screens of the [homes](https://github.com/Arborworks/homes), [economy](https://github.com/Arborworks/economy) and [kdr](https://github.com/Arborworks/kdr) mods, at the harness window of 854x480 pixels (GUI scale 2, so the screen is 427x240 GUI pixels wide, narrower than a typical desktop).

A screen built for a wide window used to run off the edge. Before: the Delete buttons of the `/homes` screen are cut off at the right and the row names at the left:

![Before: the Homes screen with the right-hand Delete buttons running past the edge of the window and the home names cut off on the left](media/ui-server-screen-rows-overflow-before.png)

Now default-width buttons share the available width when a row would overflow, so the same rows fit:

![After: the Homes screen with every row (name, Go, Delete) fully inside the window, a name field, Set home here and Done](media/ui-server-screen-rows-fit.png)

A label wider than the screen wraps onto a second line instead of running off, as with the result line of the economy `/bank` screen after Withdraw 10:

![The Coinpurse screen where the result line "Withdrew 10 coins. 40 coins left in your coinpurse. (What does not fit in your inventory drops at your feet.)" is wrapped onto two centred lines](media/ui-server-screen-label-wrap.png)

A screen opened by the server while the chat box is open (for example from a clickable chat link) now opens instead of being refused, and the title the server gave it is kept. First the chat box open, then the same moment after the server ran `/bank`:

![The chat box open at the bottom of the screen with the chat history above it](media/ui-chat-open-before-screen.png)

![The Coinpurse screen opened on top of the game while the chat box had been open](media/ui-server-screen-over-chat.png)

The example server mod has `/hello-ui`; `scripts/client-steps-server-screen.sh` runs it on a real client (type, press,
replace, close) and `scripts/join_bot.py --forge-ui` sends forged events that the server must drop.

## Live images and key polling (Arbor 0.8.0)

`Client.liveImage(name, width, height)` makes a texture whose pixels a mod replaces while it runs: a chart, a map, or a
game rendered off screen. `LiveImage.update(rgba)` takes `width * height * 4` bytes (R, G, B, A, rows from the top) from
any thread; the loader copies them and uploads on the render thread. Draw it in a canvas with
`UiCanvas.liveImage(image, x, y, width, height)`. Limits (`LiveImageLimits`): at most 512 pixels a side, 8 open images,
30 updates a second (extra updates return false and are dropped). `close()` releases the texture.

`Client.isKeyDown(glfwKey)` says whether a key is held right now, also while a mod screen is open, so a screen can
pass raw key state to a game it shows. Both are default methods that throw "needs Arbor 0.8.0 or later" on an older
Arbor.

The example `examples/strata-arcade` uses both: it runs a [Strata](https://github.com/Preponderous-Software/strata)
game headless on its own thread (through the Java FFM API and a `libstrata` the player provides with
`-Dstrata.lib=` or `STRATA_LIB`), copies each frame into a live image, and steers it with the arrow keys or WASD. Press
K in a world to open it. Proof on a real client: `scripts/client-steps-strata-arcade.sh`.

![A Strata game in a mod screen, drawn into a live image](media/ui-strata-arcade.png)
