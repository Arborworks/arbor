# Declarative UI tree (U1a, U1b)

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

Not yet: `onClose`, images, native tab and list widgets, server-driven screens (U3).

![UI demo screen](media/ui-demo-screen.png)
![After clicking a grid button](media/ui-demo-clicked.png)
![Shop tab: item icons and a list](media/ui-list-icons.png)
![Slider](media/ui-slider.png)
![Toggle and cycle button](media/ui-toggle-cycle.png)

The demo is the `ui-demo` key (default `U`) in the example client mod; `scripts/client-steps-ui-layout.sh` opens it on a
real client, types in the field, clicks buttons and checks the events.

The widgets demo is the `ui-widgets` key (default `I`); `scripts/client-steps-ui-list.sh`, `-ui-slider.sh` and
`-ui-toggle-cycle.sh` drive it on a real client and wait for the `ui-demo: ...` log lines.
