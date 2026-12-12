# Declarative UI tree (U1a)

`Client.openScreen(UiScreen)` opens a screen described as a tree of nodes. The agent builds the real client widgets
and layouts from the tree, so a mod never touches game types. It needs Arbor 0.6.0 or later; on an older Arbor the
default method throws `UnsupportedOperationException("... needs Arbor 0.6.0 or later")`. `ModScreen` is unchanged and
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
