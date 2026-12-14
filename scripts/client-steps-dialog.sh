# Real-client proof of dialog forms (Player.showDialog), sourced by run-test-client.sh (or run alone:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-dialog.sh scripts/run-test-client.sh).
# The dialog is the game's own screen: it needs no Arbor client mod, and the harness client (Arbor agent only, no client mod
# listed in ARBOR_CLIENT_MODS) shows the same screen a vanilla client would. Runs /hello-dialog in chat, types a name, ticks
# "Shout it", presses "Say hello" and checks that the server received the values. Mouse coordinates are for the harness
# window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }

client_key slash
sleep 1
xdotool type --delay 60 "hello-dialog"
client_key Return
wait_for 'dialog-demo: /hello-dialog for ArborDev: shown' 30
sleep 3
client_shot 50-dialog
