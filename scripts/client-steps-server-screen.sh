# Real-client proof of server-driven screens (Player.openScreen), sourced by client-steps-all.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-server-screen.sh scripts/run-test-client.sh).
# Runs /hello-ui in chat; the server opens the example mod's screen on this client, which types a name, presses "Say hello"
# (the server replies in chat and replaces the screen), then "Close". Mouse coordinates are for the harness window
# (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

client_key slash
sleep 1
xdotool type --delay 60 "hello-ui"
client_key Return
wait_for 'ui-server: /hello-ui for ArborDev: OPEN' 30
wait_client 'ui-client: opened server screen' 30
sleep 2
client_shot 42-server-screen
client_click 510 326      # the name text field
sleep 1
xdotool type --delay 80 "arbor"
sleep 1
client_click 420 373        # "Say hello"
wait_for 'ui-server: click hello name=arbor by ArborDev' 20
wait_client 'Hello, arbor! (from the server screen)' 20
sleep 1
client_shot 43-server-screen-replaced
client_click 601 373    # "Close"
wait_for 'ui-server: close by ArborDev' 20
wait_client 'ui-client: server screen closed by the server' 20
sleep 1
echo "STEPS: a server screen opened on a real client, typed into, clicked, replaced and closed"
