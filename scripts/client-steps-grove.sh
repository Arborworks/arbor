# Real-client proof of the Grove demo mod (examples/grove): opens the growing tree with G, waits for the painter's log
# lines (drawn, growth 25/50/75/100%), then takes ARBOR_GROVE_FRAMES screenshots while it grows and sways. Run with
#   ARBOR_CLIENT_MODS=examples/grove/build/libs/grove.jar ARBOR_CLIENT_STEPS=scripts/client-steps-grove.sh scripts/run-test-client.sh
# (ARBOR_SHOTS=<folder> keeps the frames; a GIF is `convert -delay 30 -loop 0 frame-*.png -crop 854x480+85+80 +repage grove.gif`).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
FRAMES="${ARBOR_GROVE_FRAMES:-16}"

wait_client 'grove: loaded' 30
sleep 8                         # the chat-verification toast of a fresh join has gone by then
client_key g
wait_client 'key grove pressed' 20
wait_client 'grove: drawn 320x130' 20
wait_client 'canvas: drawing 320x130 at' 20
for i in $(seq 1 "$FRAMES"); do
  client_shot "$(printf 'frame-%02d' "$i")"
  sleep 0.2
done
wait_client 'grove: growth 100%' 30
sleep 1
client_shot grove-grown
# Season tour (button positions of the 854x480 window at (85,80), GUI scale 2): the Season cycle at 305,508, Regrow at 550,508.
for n in autumn winter spring; do
  client_click 305 508
  wait_client "grove: season $(printf '%s' "$n" | sed 's/^./\U&/')" 10
  sleep 1.2
  client_shot "season-$n"
done
client_click 550 508
wait_client 'grove: regrow' 10
sleep 4
client_shot regrown-spring
echo "STEPS: Grove opened on a real client, the tree grew to 100%, ${FRAMES} frames, three seasons and a regrow were captured"
