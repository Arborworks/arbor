# Real-client proof of the UI tree's slider, sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-slider.sh scripts/run-test-client.sh).
# Opens the "UI widgets demo" with I, switches to the Settings tab, clicks the Quantity slider (0..10, step 1) to 7, then
# drags it past its right end (clamped to 10) and back to the middle, then Close. Coordinates: see client-steps-ui-list.sh.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 6 mod key' 30
sleep 8
client_key i
wait_client 'key ui-widgets pressed' 20
sleep 2
client_click 570 215            # the Settings tab
wait_client 'ui-demo: tab settings' 20
sleep 1
client_click 569 283            # the slider, 70% along its track
wait_client 'ui-demo: slider qty=7' 20
sleep 1
client_shot 45-ui-slider-7
xdotool mousemove 520 283; sleep 0.3
xdotool mousedown 1; sleep 0.3
xdotool mousemove 600 283; sleep 0.3
xdotool mousemove 700 283; sleep 0.3
xdotool mouseup 1
wait_client 'ui-demo: slider qty=10' 20
xdotool mousemove 520 283; sleep 0.3
xdotool mousedown 1; sleep 0.3
xdotool mousemove 515 283; sleep 0.3
xdotool mouseup 1
wait_client 'ui-demo: slider qty=5' 20
sleep 1
client_shot 46-ui-slider-5
client_click 510 437            # "Close"
wait_client 'ui-demo: click close' 20
sleep 1
echo "STEPS: the UI widgets demo's slider clicked, dragged, clamped and snapped on a real client"
