# Declarative UI tree (U1a)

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

`width(int)` and `height(int)` return a sized copy of a node. A tree taller than the window scrolls. The screen is
rebuilt when the window is resized; field values are kept in `UiState` and restored.

`UiHandle` (returned by `openScreen`) gives `state()`, `replaceRoot(Node)` and `close()`.

Limits (checked when the screen is built; a bad tree throws `IllegalArgumentException`): depth 12, 2000 nodes, text
4096 characters, field value 256 characters, grid 1 to 16 columns, ids `[a-z0-9_.-]{1,64}` and unique. A handler that
throws is logged, not propagated.

Not in U1a: `onClose`, sliders, toggles, cycle buttons, tabs, lists, images, server-driven screens (U3).

![UI demo screen](media/ui-demo-screen.png)
![After clicking a grid button](media/ui-demo-clicked.png)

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

