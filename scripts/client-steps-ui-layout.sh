# Real-client proof of the declarative UI tree (Client.openScreen(UiScreen)), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-layout.sh scripts/run-test-client.sh).
# Opens the example mod's "UI tree demo" with U, types in the text field, clicks a grid button and "Say hello", then Close.
# Mouse coordinates are for the harness window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 5 mod key' 30
client_key u
wait_client 'key ui-demo pressed' 20
sleep 2
client_shot 40-ui-demo-screen
client_click 540 247            # the Name text field
sleep 1
xdotool type --delay 80 "arbor"
wait_client 'ui-demo: change name=arbor' 20
client_click 382 311            # grid button A1
wait_client 'ui-demo: click a1' 20
client_click 638 359            # grid button B3
wait_client 'ui-demo: click b3' 20
client_click 416 423            # "Say hello"
wait_client 'ui-demo: click hello name=arbor' 20
sleep 1
client_shot 41-ui-demo-clicked
client_click 604 423            # "Close"
wait_client 'ui-demo: click close' 20
sleep 1
echo "STEPS: the UI tree demo opened, typed into, clicked and closed on a real client"
