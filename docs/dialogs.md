# Dialog forms for vanilla clients (`Player.showDialog`)

A server mod can show a real form to a player whose client has **no mod at all**, using the game's own dialog screen.
Needs Arbor 0.8.0 or later (an older Arbor throws `UnsupportedOperationException("Player.showDialog needs Arbor 0.8.0 or later")`).

```java
DialogSpec spec = DialogSpec.builder("New message")
        .body("Write to a player who has joined this server.")
        .text("to", "To", "", 16)
        .textArea("message", "Message", "", 500, 6)
        .toggle("urgent", "Mark as urgent", false)
        .number("copies", "Copies", 1, 5, 1, 1)
        .options("tone", "Tone", "plain", new DialogSpec.Option("plain", "Plain"), new DialogSpec.Option("warm", "Warm"))
        .button("send", "Send")
        .button("cancel", "Cancel")
        .build();
player.showDialog(spec, answer -> {
    if (answer.button().equals("send")) {
        send(answer.text("to"), answer.text("message"), answer.flag("urgent"), (int) answer.number("copies"));
    }
});
```

| Builder call | Shows | Answer |
| --- | --- | --- |
| `body(text)` | a paragraph | none |
| `text(key, label, initial, maxLength)` / `textArea(..., maxLines)` | a text box | the text |
| `toggle(key, label, initial)` | a checkbox | `"true"` / `"false"` (`answer.flag(key)`) |
| `number(key, label, min, max, step, initial)` | a slider | the number (`answer.number(key)`) |
| `options(key, label, initial, Option...)` | a cycle button | the chosen option id |
| `button(id, label)` | a button; pressing any closes the dialog | `answer.button()` |

The callback runs once, on the server thread. Escape (unless `canClose(false)`) answers nothing, so keep no state that needs a reply.
`showDialog` returns a `DialogHandle` (`isOpen()`, `close()`).

## Why a new builder and not a vanilla backend for `UiScreen`

`UiScreen` trees (docs/ui.md) are layouts: rows, grids, tabs, lists, images, canvases and live `replace`/`setText` updates. The game's dialogs
are a fixed form: a title, a column of body lines and inputs, and a grid of buttons, answered in one go, with no update after
they are shown. Most trees (every row with several buttons, Homes, Shop lists, the minimap) have no honest mapping, and a silent
approximation would hide controls from the player. A separate, small builder says exactly what a dialog can do, so a mod
chooses it on purpose; a mod can still try `openScreen` first and fall back to `showDialog` when the status is `NO_ARBOR`
(as the mailboxes mod does). A generic `UiScreen` to dialog translation for the simple column-of-fields case can be added later on top of this.

## Answers are untrusted

See docs/hooks.md ("Dialog forms for vanilla clients"): per-dialog 128-bit token issued to one player, valid once and for
10 minutes, values re-checked against the spec, at most 8 open dialogs per player, invalid answers dropped and logged. A mod
needs no extra checks, but should still treat the text as player input.

## Nothing is saved

A dialog lives in memory and on the client's screen only. No registry entry, datapack, scoreboard or chunk data is written, so removing
Arbor (or the mod) leaves a world that loads without warnings. `scripts/run-test-server.sh` shows dialogs, stops the server and
scans the saved world (`scripts/check-world-clean.py`) for any trace.

## Proofs

- `scripts/run-test-server.sh`: a vanilla-protocol bot receives the dialog, sends forged answers (unknown token, bad button, bad values, wrong payload, none) that are dropped, answers once (delivered), replays it (dropped).
- `scripts/client-steps-dialog.sh`: the real client shows the dialog (screenshot below).
