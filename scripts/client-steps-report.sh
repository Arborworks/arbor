# Real-client proof of the Mods screen's "Save a report" button, for scripts/run-test-client.sh:
#   ARBOR_CLIENT_STEPS=scripts/client-steps-report.sh scripts/run-test-client.sh
# Sourced once the player is in the world with no screen open. Mouse coordinates are for the harness window
# (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2). ARBOR_REPORT_BUTTON_Y is the button's screen y.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
wait_client 'joined an Arbor server: toast "1 mod(s): ' 30
sleep 12
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen: 1 client mod(s), 1 server mod(s)' 20
sleep 2
client_shot 40-mods-screen-with-report-button
if [ -n "${ARBOR_REPORT_BUTTON_Y:-}" ]; then
  client_click 510 "$ARBOR_REPORT_BUTTON_Y"
  wait_client 'mods screen: saved the report arbor-reports/arbor-report-' 20
  client_key Escape        # the Mods screen closes to the pause menu it was opened from
  sleep 2
  client_click 510 235     # Back to Game
  sleep 2
  client_key t             # open the chat so the line stays on screen
  sleep 2
  client_shot 41-report-saved-chat
  REPORT=$(ls "$GAME"/arbor-reports/arbor-report-*.zip | tail -1)
  mkdir -p "$SHOTS/report-unpacked" && python3 -I -c 'import sys,zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$REPORT" "$SHOTS/report-unpacked"
  echo "STEPS: report $REPORT unpacked to $SHOTS/report-unpacked"
fi
