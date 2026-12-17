# ARBOR_TITLE_ONLY=1 steps (sourced by run-test-client.sh): opens the Mods screen from the title screen, clicks
# "Tree theme: On" (ARBOR_TOGGLE_XY, root-window pixels), waits for the resource reload and shots the result.
# The window is 854x480 at the Xvfb origin offset the screenshots show; GUI scale 2.
click_at() { local w; w=$(client_window); [ -n "$w" ] && xdotool windowfocus --sync "$w" 2>/dev/null || true; xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
click_at 170 108                      # "Mods (N)" at the top left of the title screen
wait_client 'mods screen:' 30
sleep 4
client_shot 02-mods-on
if [ -n "${ARBOR_TOGGLE_XY:-}" ]; then
  click_at ${ARBOR_TOGGLE_XY}
  wait_client 'tree theme: resources reloading' 60
  sleep 12
  client_shot 03-mods-after-toggle
  click_at ${ARBOR_DONE_XY:-512 540}
  sleep 6
  client_shot 04-title-after-toggle
fi
