# Real-client proof of the UI canvas (Ui.canvas), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-canvas.sh scripts/run-test-client.sh).
# Opens the example mod's "Canvas demo" with V: a gradient, outlines, scaled text, a vanilla texture and items drawn by
# a mod painter. Waits on the painter's log line, takes screenshots, closes with the Close button.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 7 mod key' 30
client_key v
wait_client 'key canvas-demo pressed' 20
wait_client 'canvas-demo: drawn 240x110' 20
sleep 8                         # the chat-verification toast of a fresh join has gone by then
client_shot 42-ui-canvas
sleep 1
client_shot 43-ui-canvas-steady
client_click 510 457            # "Close"
wait_client 'canvas-demo: click close' 20
sleep 1
echo "STEPS: the UI canvas drew a gradient, outlines, scaled text, a texture and items on a real client"
