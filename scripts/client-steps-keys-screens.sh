# Real-client proof of keys, chat, action bar and mod screens, for scripts/run-test-client.sh:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-keys-screens.sh scripts/run-test-client.sh
# Sourced once the player is in the world (helpers: client_key, client_shot, wait_client). Mouse
# coordinates are for the harness window (Xvfb 1024x640, game window 854x480 at 85,80).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 3 mod key' 5
# J: chat message + action bar
client_key j
wait_client 'key say-hello pressed' 20
wait_client '\[CHAT\] hello from the arbor example mod' 20
sleep 1
client_shot 02-chat-actionbar
# K: mod screen; click "Say hello", then "Close"
client_key k
wait_client 'key open-menu pressed' 20
sleep 2
client_shot 03-mod-screen
client_click 510 347
wait_client "screen button 'Say hello' clicked" 20
wait_client '\[CHAT\] hello from the example screen' 20
client_click 510 395
sleep 2
client_shot 04-screen-closed
# Showcase: G -> network request -> the server gives the virtual ruby -> reply on the HUD; then
# right-click uses it -> the server's item-use event sees its arbor_id -> another reply.
client_key g
wait_client 'key ask-ruby pressed; request sent: true' 20
wait_for 'ruby requested by ArborDev over the network; given: true' 20
wait_for 'gave 1 x hello-arbor:ruby (stand-in minecraft:emerald) to ArborDev' 5
wait_client 'got ruby reply: the server gave you a Ruby' 20
sleep 2
client_shot 04a-ruby-given
# With the test pack (run-test-client.sh pushes it; ARBOR_CLIENT_PACK=0 turns it off), hotbar slot 1 must
# show the pack's red gem (the generated texture), not the game's missing-model magenta/black or an emerald.
if [ "${ARBOR_CLIENT_PACK:-1}" = 1 ]; then
  RUBY_PIXEL=$(convert "$SHOTS/04a-ruby-given.png" -format '%[pixel:p{350,537}]' info:)
  python3 -I -c 'import re,sys; r,g,b=map(int,re.findall(r"\d+",sys.argv[1])[:3]); sys.exit(0 if r>150 and g<90 and b<110 else 1)' "$RUBY_PIXEL" \
    || { echo "the ruby in hotbar slot 1 is not the pack's red gem: $RUBY_PIXEL" >&2; exit 1; }
  echo "proof: the virtual ruby renders with the pushed pack's model on the real client (hotbar pixel $RUBY_PIXEL)"
fi
xdotool click 3
wait_for 'ArborDev uses minecraft:emerald x1 (MAIN_HAND), arbor id hello-arbor:ruby' 20
wait_for 'ArborDev used the hello-arbor:ruby; telling their client' 5
wait_client 'got ruby reply: you used the Ruby (hello-arbor:ruby)' 20
sleep 1
client_shot 04b-ruby-used
# Controls: Esc, Options, Controls, Key Binds, scroll to the end, rebind "Say hello" to M
client_key Escape
sleep 2
client_click 404 379
sleep 2
client_click 668 321
sleep 2
client_click 670 173
sleep 2
xdotool mousemove 510 300
xdotool click --repeat 600 --delay 8 5
sleep 2
client_shot 05-keybinds-mod-category
client_click 660 469
sleep 1
client_key m
sleep 1
client_shot 06-rebound-to-m
for _ in 1 2 3 4; do client_key Escape; sleep 1; done
sleep 2
client_key m
for _ in $(seq 1 20); do
  [ "$(grep -c 'key say-hello pressed' "$CLIENT_LOG")" -ge 2 ] && break
  sleep 1
done
[ "$(grep -c 'key say-hello pressed' "$CLIENT_LOG")" -ge 2 ] || { echo "rebound key M did not fire say-hello" >&2; exit 1; }
sleep 1
client_shot 07-after-rebound-press
echo "STEPS: keys, chat, action bar, mod screen, the ruby showcase, controls and rebinding proven"
