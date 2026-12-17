# Tree theme

On the 26.3 client, Arbor dresses the main menu as a forest: a pixel-art tree panorama, an "ARBOR" wordmark under the
Minecraft logo (in place of "Java Edition"), tree-themed splash texts, wood and leaf buttons, a few dozen leaves
falling between the panorama and the buttons, and an "Arbor 0.8.0 · N mods" line above the game's version text. The
Minecraft logo itself is untouched. It is on by default.

## Turning it off

The Mods screen (title or pause menu, "Mods (N)") has a **Tree theme: On** button. A click flips it, saves it and
reloads the resources at once (the screen flashes the usual loading overlay); no restart is needed. The setting is a
line in `config/arbor.properties`:

```properties
theme=true
```

`theme=false` restores the vanilla look completely: no pack, no leaves, no extra line. Arbor never writes the
player's `options.txt`.

## How it works

- The art is an ordinary resource pack inside the agent jar (`agent/resources/arbor-theme-pack/`). At the end of
  `PackRepository.<init>(RepositorySource...)` (hook `pack_repository_built`) the agent adds one `RepositorySource` to
  the client's repository. The source offers one required, fixed-on-top pack (`arbor_theme`) while the theme is on and
  nothing while it is off, so the game's own `rebuildSelected` keeps the pack selected at the top whatever
  `options.txt` lists. The Resource Packs screen shows it locked. Toggling calls `PackRepository.reload()` and
  `Minecraft.reloadResourcePacks()`.
- A server resource pack still wins over the theme (server packs sit above it); other player-chosen packs lose to it
  only where both replace the same file.
- The leaves and the version line are drawn by two more hooks in `TitleScreen.extractRenderState`: one just before
  `Screen.extractRenderState` (after the panorama, before the widgets) and one at the end. The leaf sprites are
  `assets/arbor/textures/gui/theme/leaves_sheet.png` in the pack, so they follow the same switch. The cost is logged
  (`title decor: ... us per frame`) every 600 frames on the title screen.
- Pack contents: `panorama_0..5.png`, `edition.png` (the wordmark), `texts/splashes.txt`, and the three button
  sprites (`button`, `button_highlighted`, `button_disabled`, each with its `.mcmeta`).

Known limits: a title screen that is already open keeps the splash text it picked, so right after switching the theme
the splash is still the old one until the next start. A server resource pack sits above the theme.

![Theme on](media/theme-title-on.png)
![Theme off](media/theme-title-off.png)
![The Mods screen with the toggle](media/theme-mods-screen.png)

## Proof

`ARBOR_TITLE_ONLY=1 ARBOR_THEME=off scripts/run-test-client.sh` starts the real client on the title screen (no
server) and shots it; `ARBOR_CLIENT_STEPS=scripts/client-steps-theme-toggle.sh` clicks through the Mods screen toggle.

## Art

The art is original pixel art released under CC0 (`art/ART-LICENSE.txt`, `art/preview.png`). The generator scripts are in `art/src/`;
`python3 art/src/make_pack.py` (numpy and Pillow) regenerates every image and copies it into the pack.
