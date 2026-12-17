# Shared and personal config settings

A mod's config file (`config/<mod id>.properties`) holds each machine's own values. Some settings should not
differ between players on one server (a speed multiplier, a stack size): a client with another value breaks
gameplay silently. A mod can mark such keys **shared**; the server's value then counts while the player is
joined, and the player's own value is back on leaving.

```java
@Override public void onLoad(ModContext context) {
    ModConfig config = context.config();
    config.declare("volume", ConfigScope.SHARED);         // the server's value applies while joined
    config.declare("greeting", ConfigScope.SHARED, true); // shared, read only at start: listed, not applied
    // every other key stays PERSONAL
}
```

The default methods throw "needs Arbor 0.9.0 or later" on an older Arbor.

## Rules

- **Opt-in on both sides.** The server sends the values of keys its copy of the mod declared shared. The client
  uses a value only for a key its own copy of the mod also declared shared, so a server can never reach a
  personal setting or a key a mod did not offer.
- **Memory only.** The server's values are held in memory while joined. `ModConfig.get`, `getInt` and
  `getBoolean` return them; the player's file is never written with them, not even by the generated config
  screen's Save.
- **Reverts on leave.** Leaving the server (or reaching the title screen) drops them. A mod whose value
  changed on join or on leave gets `ArborMod.onConfigChanged(config)`, so a mod that caches a value can reread it.
- **Needs restart.** `declare(key, scope, true)` marks a key the mod only reads at start. The server's value is not
  applied; if it differs from the player's, it is listed.
- **Wire.** Channel `arbor/settings` (server to client, after the caps answer), text lines in the style of
  `arbor/modset` (docs/mod-set-sync.md): a header `arbor-settings 1`, then `set <mod> <key> <S|R> <value>` with
  key and value percent-encoded; unknown lines are ignored; at most 256 values of at most 1024 characters. An
  older peer ignores the channel. A server without the mod, or a client without the declaration, sends or uses
  nothing.

## Server owners: `/arbor settings`

Operators (level 3) and the console:

- `/arbor settings` lists the shared values the server sends (`mod.key = value`, `(needs restart)` where it applies).
- `/arbor settings resend` sends them to every joined Arbor client now.
- `/arbor settings reload` re-reads every mod's config file, then resends, so a changed shared value reaches players
  without a rejoin. A client's mod gets `onConfigChanged` with the new value.

## What the player sees

The generated config screen marks each shared key. While joined, a key the server sets is shown with a
**[set by server]** badge, its value, and the player's own value in grey, and has no edit box. A shared key
that needs a restart and differs shows **[needs restart]** with the server's value. The Mods screen lists
"Settings from this server".

![Config Demo's config screen while joined: volume is set by the server, greeting needs a restart](media/client-shared-settings-config-screen.png)

![The Mods screen lists the settings from the server](media/client-shared-settings-mods-screen.png)

![After `/arbor settings reload`, the client shows the new value 25 without rejoining](media/client-shared-settings-live-change.png)

## Proof

`scripts/run-test-shared-settings.sh` starts a real server and a real client (config-demo on both sides, with
different values), joins, and checks that the mod sees `volume=11` from the server while the file keeps
`volume=3`, that `greeting=bonjour` is only listed, and that leaving restores `volume=3`. It also edits the server's file to `volume=25`, runs `/arbor settings reload` from the
server console, and checks that the client's mod sees `volume=25` while joined.
