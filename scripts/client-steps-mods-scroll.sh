# Real-client proof of the scrolling Mods screen and the automatic config screen, for scripts/run-test-client.sh:
#   ARBOR_CLIENT_MODS="build/client-test-mods/config-demo.jar build/client-test-mods/filler-mods.jar" \
#   ARBOR_CLIENT_STEPS=scripts/client-steps-mods-scroll.sh scripts/run-test-client.sh
# Eleven extra client mods make the Mods screen's list taller than the window; config-demo has a config file
# and no screen of its own. Sourced once the player is in the world. Coordinates: Xvfb 1024x640, game window
# 854x480 at 85,80, GUI scale 2 (screen pixel = 85 + 2 * gui x, 80 + 2 * gui y).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
client_wheel_down() { xdotool mousemove "$1" "$2"; sleep 0.3; for _ in $(seq 1 "$3"); do xdotool click 5; sleep 0.15; done; }
count_client() { grep -c -- "$1" "$CLIENT_LOG" || true; }

wait_client 'registered 8 mod key' 30
sleep 3
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen: 12 client mod(s)' 30
wait_client 'mod screen Arbor mods scrolls' 10
sleep 2
client_shot 30-mods-scroll-top
# Mouse wheel down over the column: the list moves and the last rows (Configure buttons) come into view
client_wheel_down 510 300 40
sleep 2
client_shot 31-mods-scroll-bottom
# Configure Config Demo (first button once scrolled to the bottom; the report and tree-theme rows below it keep it at this height): the screen made from the mod's properties
client_click 510 291
wait_client 'mods screen: opening the config screen of config-demo' 20
sleep 2
client_shot 32-auto-config-screen
# Edit two values in the edit boxes (select all, type), Save: the file changes and the mod hears about it
client_click 510 232
xdotool key ctrl+a
sleep 0.3
xdotool type --delay 120 hola
client_click 510 376
xdotool key ctrl+a
sleep 0.3
xdotool type --delay 120 11
sleep 1
client_shot 33-auto-config-edited
CONFIG_FILE="$GAME/config/config-demo.properties"
grep -q '^greeting=hello' "$CONFIG_FILE" || { echo "config file did not have the default greeting before Save" >&2; exit 1; }
client_click 510 443
wait_client 'config screen: saved config-demo.properties' 20
wait_client 'config changed: greeting=hola volume=11 loud=false' 20
grep -q '^greeting=hola' "$CONFIG_FILE" && grep -q '^volume=11' "$CONFIG_FILE" || { echo "config file was not changed by Save" >&2; cat "$CONFIG_FILE" >&2; exit 1; }
sleep 1
client_shot 34-auto-config-saved
client_click 510 491
sleep 2
client_shot 35-back-on-mods-screen
echo "proof: the Mods screen scrolls with the mouse wheel (12 client mods), and the generated config screen saved greeting=hola volume=11 to config-demo.properties and config-demo's onConfigChanged saw them"
