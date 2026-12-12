# Real-client proof of the UI tree's toggle (checkbox) and cycle button, sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-toggle-cycle.sh scripts/run-test-client.sh).
# Opens the "UI widgets demo" with I, switches to the Settings tab, ticks "Notify me", cycles Mode twice
# (Normal -> Hard -> Easy), unticks, then Close. Coordinates: see client-steps-ui-list.sh.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 5 mod key' 30
sleep 8
client_key i
wait_client 'key ui-widgets pressed' 20
sleep 2
client_click 570 215            # the Settings tab
wait_client 'ui-demo: tab settings' 20
sleep 1
client_click 460 327            # the "Notify me" checkbox
wait_client 'ui-demo: toggle flag=true' 20
sleep 1
client_click 510 373            # the Mode cycle button: Normal -> Hard
wait_client 'ui-demo: cycle mode=Hard' 20
sleep 1
client_shot 47-ui-toggle-cycle
client_click 510 373            # Hard -> Easy (wraps)
wait_client 'ui-demo: cycle mode=Easy' 20
client_click 460 327            # untick
wait_client 'ui-demo: toggle flag=false' 20
sleep 1
client_click 510 437            # "Close"
wait_client 'ui-demo: click close' 20
sleep 1
echo "STEPS: the UI widgets demo's toggle and cycle button changed value on a real client"
