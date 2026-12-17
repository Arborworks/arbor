# Real-client proof of the Mods screen and HUD anchors, for scripts/run-test-client.sh (run after
# client-steps-keys-screens.sh by client-steps-all.sh, or alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-mods-screen.sh scripts/run-test-client.sh).
# Sourced once the player is in the world with no screen open. Mouse coordinates are for the harness
# window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2). It ends on the title screen.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
count_client() { grep -c -- "$1" "$CLIENT_LOG" || true; }

# Joining the Arbor server showed a toast with its mods
wait_client 'joined an Arbor server: toast "1 mod(s): ' 30
# HUD: anchored labels with panels (the toast that covers the top right fades after a while)
wait_client 'HUD anchors drawn (427x240)' 30
sleep 12
client_shot 20-hud-anchors
# Pause menu: the Mods button sits in the top-left corner, clear of the vanilla buttons
client_key Escape
sleep 2
client_shot 21-pause-with-mods-button
# Mods screen from the pause menu: client mods and the server's mods (the handshake list)
client_click 153 108
wait_client 'mods screen: 1 client mod(s), 1 server mod(s)' 20
sleep 2
client_shot 22-mods-screen
# Its Configure button (the screen is centred: a server whose mod set differs adds a status line and the Match button above it; the list then scrolls and Done stays at y 523) opens the example mod's config screen; Close returns to the Mods screen
client_click 510 363
wait_client 'mods screen: opening the config screen of hello-arbor-client' 20
sleep 2
client_shot 23-config-screen
client_click 510 384
wait_client 'config screen closed' 20
sleep 2
client_shot 24-back-on-mods-screen
# Done returns to the pause menu it was opened from
client_click 510 523
sleep 2
client_shot 25-back-on-pause-menu
# Disconnect: the leave-world event fires (quick-play started us on a server, so the game then shows the
# multiplayer list; Back goes to the title screen, which has its own Mods button)
client_click 510 427
wait_client 'left the world or server' 30
# Leaving unloads the server's resource pack: the game reloads its resources, and clicks during the reload
# are lost (slow on a busy machine). Click Back until the title screen is shown again (the example mod logs
# each time); nothing on the title screen sits at that spot, so a repeated click does no harm.
titles=$(count_client 'title screen shown')
for _ in $(seq 1 24); do
  sleep 5
  [ "$(count_client 'title screen shown')" -gt "$titles" ] && break
  client_click 745 523
done
[ "$(count_client 'title screen shown')" -gt "$titles" ] || { echo "timed out waiting for the title screen" >&2; exit 1; }
sleep 2
client_shot 26-title-screen-mods-button
client_click 153 108
wait_client 'mods screen: 1 client mod(s), no Arbor server' 20
sleep 2
client_shot 27-mods-screen-no-server
[ "$(count_client 'joined a world or server')" -eq 1 ] || { echo "join event count is not 1" >&2; exit 1; }
[ "$(count_client 'left the world or server')" -eq 1 ] || { echo "leave event count is not 1" >&2; exit 1; }
echo "STEPS: Mods button (pause + title), Mods screen with server mods, config screen, HUD anchors, join/leave proven"
