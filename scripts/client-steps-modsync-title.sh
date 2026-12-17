# Launch 1 of `scripts/test-modsync-fix.sh title`: policy require removes the client; from the title screen the Mods
# button still opens the match screen (the server's message is kept after leaving), and the fix is accepted there.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
count_client() { grep -c -- "$1" "$CLIENT_LOG" || true; }
wait_client "modsync: server mod set fp" 30
wait_for 'network: removing ArborDev: This server requires its mod set: ' 60
sleep 3
client_shot 40-removed-by-require
titles=$(count_client 'title screen shown')
client_key Shift_L   # focus the game window (a click alone is not enough)
sleep 1
client_click 510 395   # Back to Server List
sleep 3
for _ in $(seq 1 60); do
  [ "$(count_client 'title screen shown')" -gt "$titles" ] && break
  client_click 745 523   # Back (multiplayer list -> title)
  sleep 5
done
[ "$(count_client 'title screen shown')" -gt "$titles" ] || { client_shot 41-stuck; echo "timed out waiting for the title screen" >&2; exit 1; }
sleep 3
client_shot 41-title-screen
client_click 153 108   # the Mods button on the title screen
wait_client 'mods screen: ' 30
sleep 2
client_shot 42-mods-screen-from-title
client_click 510 "${MODSYNC_TITLE_MATCH_Y:-317}"
wait_client 'modsync: match screen opened: ' 20
sleep 2
client_shot 43-match-screen-from-title
client_click 233 442
sleep 1
client_click 430 487
wait_client 'modsync: staged 2 mod(s) in mods-staged/' 60
sleep 2
client_shot 44-staged-from-title
wait_for 'modsync: served config-demo' 10
wait_for 'modsync: served hello-arbor-client' 10
