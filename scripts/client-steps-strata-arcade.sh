# Real-client proof of the Strata arcade example (examples/strata-arcade): a Strata game rendered headless on its own
# thread, shown in a UI screen through Client.liveImage and steered with Client.isKeyDown. Needs a built libstrata:
#   STRATA_LIB=/path/to/libstrata.so ARBOR_CLIENT_MODS=examples/strata-arcade/build/libs/strata-arcade.jar \
#   ARBOR_CLIENT_STEPS=scripts/client-steps-strata-arcade.sh scripts/run-test-client.sh
# (ARBOR_SHOTS=<folder> keeps the screenshots.)
wait_client 'strata-arcade: loaded' 30
sleep 8                         # the chat-verification toast of a fresh join has gone by then
client_key k
wait_client 'key strata-arcade pressed' 20
wait_client 'strata-arcade: engine up' 30
wait_client 'strata-arcade: first frame rendered' 30
sleep 2
client_shot arcade-start
for k in Right Up Left Down; do  # hold each arrow for a moment so the player visibly moves
  w=$(client_window); [ -n "$w" ] && xdotool windowfocus --sync "$w" 2>/dev/null || true
  xdotool keydown "$k"; sleep 0.8; xdotool keyup "$k"
  client_shot "arcade-$(printf '%s' "$k" | tr 'A-Z' 'a-z')"
done
echo "STEPS: the Strata arcade opened on a real client, rendered frames through a live image and took arrow-key input"
