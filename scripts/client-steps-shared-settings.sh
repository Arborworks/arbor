# Real-client proof of shared settings, for scripts/run-test-shared-settings.sh. Coordinates: Xvfb 1024x640,
# game window 854x480 at 85,80, GUI scale 2.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
count_client() { grep -c -- "$1" "$CLIENT_LOG" || true; }

# Joined: the server's volume=11 reached the mod; greeting (needs restart) only listed
wait_client 'config changed: greeting=hello volume=11 loud=false' 60
wait_client 'shared settings: the server.s values reached 1 mod(s), 1 setting(s) need a restart' 20
grep -q 'config-demo.greeting = bonjour needs a restart' "$CLIENT_LOG" || { echo "greeting not listed as needing a restart" >&2; exit 1; }
sleep 3
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen: 1 client mod(s), 1 server mod(s)' 30
sleep 2
client_shot 40-mods-screen-server-settings
# Configure Config Demo (y 435 with the Match button and status line above it; the list scrolls, Done stays at y 523; Back on the config screen is y 491): volume is "set by server", greeting "needs restart"
client_click 510 435
wait_client 'mods screen: opening the config screen of config-demo' 20
sleep 2
client_shot 41-config-screen-set-by-server
client_click 510 491
sleep 2
client_click 510 523
sleep 2
# the player's own file never got the server's value
grep -q '^volume=3' "$GAME/config/config-demo.properties" && ! grep -q 'volume=11' "$GAME/config/config-demo.properties" \
  || { echo "own file changed while joined" >&2; cat "$GAME/config/config-demo.properties" >&2; exit 1; }
# The server owner changes the shared value; /arbor settings lists it, reload re-reads the file and pushes it live
client_key Escape
sleep 2
echo 'arbor settings' >&3
wait_for 'shared setting' 20
sed -i 's/^volume=11/volume=25/' "$SERVER_DIR/config/config-demo.properties"
echo 'arbor settings reload' >&3
wait_for 'settings: re-read 1 config file(s), 1 mod(s) with a changed shared value' 20
wait_client 'config changed: greeting=hello volume=25 loud=false' 30
sleep 1
client_key Escape
sleep 2
client_click 153 108
sleep 3
client_shot 43-mods-screen-after-live-change
client_click 510 435
sleep 3
client_shot 44-config-screen-after-live-change
client_click 510 491
sleep 2
client_click 510 523
sleep 2
grep -q '^volume=3' "$GAME/config/config-demo.properties" || { echo "own file changed by the live update" >&2; exit 1; }
# Disconnect: the player's own values are back
client_click 510 427
wait_client 'config changed: greeting=hello volume=3 loud=false' 30
wait_client 'shared settings: left the server, 1 mod(s) back to their own values' 10
sleep 8
client_shot 42-left-server
! grep -q 'volume=11' "$GAME/config/config-demo.properties" || { echo "server value reached the player's file" >&2; exit 1; }
echo "STEPS: server values applied in memory, set-by-server badge, own file untouched, live change via /arbor settings reload (volume 11 to 25), reverted on leave"
