This is a Minecraft 26.3 **dedicated server** with the mc-lathe agent, not the game client. The window
you see is the server's own Swing window (log, player list, a console line at the bottom). Everything
runs on 127.0.0.1 in offline mode with a fresh flat world per session; a scripted bot, `LatheBot`, is
the player (it chats, uses, breaks and places blocks, runs `/sethome`, and runs `/home` after it is moved).

Steer the game by typing commands into the console field at the bottom of the window and pressing Return
(no leading slash), for example `execute in minecraft:the_nether run tp LatheBot 8 100 8`. Click the
field first. `pt state` shows the probe's view: tick, the first player's position, and every player with
their dimension. `pt events` shows `server_started`, `player_joined`, `player_left`, `block_placed`,
`block_broken`, `chat` and `teleported` (with `from`/`to` dimension and position).

The probe is the `playtest-probe` mod (public mc-lathe API only); it writes nothing unless the launch
script passes `-Dmclathe.playtest.out`. See tests/playtest/launch.sh for the exact setup.
