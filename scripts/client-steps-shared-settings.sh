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
# Configure Config Demo: volume is "set by server", greeting "needs restart"
client_click 510 395
wait_client 'mods screen: opening the config screen of config-demo' 20
sleep 2
client_shot 41-config-screen-set-by-server
client_click 510 479
sleep 2
client_click 510 491
sleep 2
# the player's own file never got the server's value
grep -q '^volume=3' "$GAME/config/config-demo.properties" && ! grep -q 'volume=11' "$GAME/config/config-demo.properties" \
  || { echo "own file changed while joined" >&2; cat "$GAME/config/config-demo.properties" >&2; exit 1; }
# Disconnect: the player's own values are back
client_click 510 427
wait_client 'config changed: greeting=hello volume=3 loud=false' 30
wait_client 'shared settings: left the server, 1 mod(s) back to their own values' 10
sleep 8
client_shot 42-left-server
! grep -q 'volume=11' "$GAME/config/config-demo.properties" || { echo "server value reached the player's file" >&2; exit 1; }
echo "STEPS: joined server values applied in memory (volume=11, greeting listed for restart), set-by-server badge, own file untouched, reverted on leave"
