# Screenshots for the "Mods built on Arbor" gallery in README.md and the sidebar/command examples in
# docs/hooks.md: the catalogue mods kdr, mailboxes and medieval-economy as server mods. Rerun (jars built in
# the mod repositories, https://github.com/Arborworks/kdr, mailboxes and medieval-economy; JDK 25 and the client files as in
# scripts/run-test-client.sh):
#   ARBOR_SHOTS=<folder> ARBOR_SERVER_MODS="<kdr.jar> <mailboxes.jar> <medieval-economy.jar>" \
#   ARBOR_CLIENT_STEPS=scripts/client-steps-doc-shots-gallery.sh scripts/run-test-client.sh
# Then crop each shot: convert in.png -crop 854x480+85+80 +repage -strip out.png
# Sourced once the player is in the world with no screen open (1024x640 display, game window 854x480 at 85,80).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
chat_cmd() { client_key t; sleep 1; xdotool type --delay 40 "$1"; sleep 0.5; client_key Return; }

wait_client 'HUD text drawn' 60
sleep 12
echo "op ArborDev" >&3
sleep 2
chat_cmd "/balance"
sleep 1.5
client_shot m01-economy-balance
sleep 9
# A second player (the scripted bot) sends mail to ArborDev
python3 -I "$REPO/scripts/join_bot.py" "$ARBOR_PORT" ArborBot 25 "--run=mail send ArborDev The market opens at dawn" > "$SHOTS/bot.log" 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 60
sleep 6
client_shot m02-mail-received
sleep 4
chat_cmd "/mail list"
sleep 1.5
client_shot m03-mail-list
sleep 9
# A death: the console kills ArborDev; the death screen, then Respawn
echo "kill ArborDev" >&3
sleep 4
client_shot m04-death-screen
client_click 512 363
sleep 5
chat_cmd "/kdr"
sleep 1.5
client_shot m05-kdr
sleep 9
chat_cmd "/kdrboard"
sleep 3
client_shot m06-kdr-sidebar
sleep 1
wait $BOT_PID 2>/dev/null || true
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen:' 20
sleep 2
client_shot m07-mods-screen
