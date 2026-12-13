# Real-client proof of the UI tree's tabs, list and item icons, sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-ui-list.sh scripts/run-test-client.sh).
# Opens the example mod's "UI widgets demo" with I (Shop tab: three item icons, a three-row list), selects two rows,
# switches to the Settings tab and back, then Close. Coordinates are for the harness window (Xvfb 1024x640, game
# window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

wait_client 'registered 6 mod key' 30
sleep 8                         # lets the "chat messages can't be verified" toast leave the top right
client_key i
wait_client 'key ui-widgets pressed' 20
sleep 2
client_shot 42-ui-shop-tab
client_click 510 347            # list row "Iron ingot"
wait_client 'ui-demo: select row2' 20
client_click 510 391            # list row "Emerald"
wait_client 'ui-demo: select row3' 20
sleep 1
client_shot 43-ui-list-selected
client_click 570 215            # the Settings tab
wait_client 'ui-demo: tab settings' 20
sleep 1
client_shot 44-ui-settings-tab
client_click 437 235            # back to the Shop tab (the shorter Settings content re-centres the screen)
wait_client 'ui-demo: tab shop' 20
sleep 1
client_click 510 455            # "Close"
wait_client 'ui-demo: click close' 20
sleep 1
echo "STEPS: the UI widgets demo's tabs, list rows and item icons worked on a real client"
