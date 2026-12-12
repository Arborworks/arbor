# Real-client proof of ClientEvents.onScreenBuilt (U4a): the example mod adds a "UI demo" button to the vanilla title,
# pause and options screens. For each screen the agent logs every widget rectangle ("screen-hooks: KIND widget ..."),
# client-steps-screen-hooks.py checks from those lines that the button is there and overlaps no other widget, and the
# button is then clicked (its position is read from the log) and opens the UI tree demo.
# Sourced by client-steps-all.sh (or alone: ARBOR_CLIENT_STEPS=scripts/client-steps-screen-hooks.sh scripts/run-test-client.sh).
# Part one runs now (in the world, no screen open): the pause menu and the options screen opened from it; it ends back in
# the world. screen_hooks_title (part two) runs when the player is on the title screen and a mod screen is open
# (client-steps-all.sh calls it at the end), and ends on the title screen. Window: game window 854x480 at 85,80, GUI scale 2.
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
hooks_py() { python3 -I "$REPO/scripts/client-steps-screen-hooks.py" "$@"; }
hooks_count() { grep -c -- "screen-hooks: $1 built:" "$CLIENT_LOG" || true; }
hooks_wait_build() { # KIND count-before
  for _ in $(seq 1 30); do
    [ "$(hooks_count "$1")" -gt "$2" ] && return 0
    sleep 1
  done
  echo "timed out waiting for the $1 screen to be built" >&2; tail -20 "$CLIENT_LOG" >&2; exit 1
}
hooks_click() { # KIND label: click the middle of the widget (from the logged rectangle)
  local at; at=$(hooks_py rect "$CLIENT_LOG" "$1" "$2") || exit 1
  client_click $at
}
# the example mod's button on the screen that is showing: checked, shown, clicked (opens the UI demo), closed again
hooks_exercise() { # KIND shot-name
  hooks_py check "$CLIENT_LOG" "$1" || exit 1
  sleep 1
  client_shot "$2"
  local clicks; clicks=$(grep -c -- "screen button clicked on $1" "$CLIENT_LOG" || true)
  hooks_click "$1" "UI demo"
  for _ in $(seq 1 20); do
    [ "$(grep -c -- "screen button clicked on $1" "$CLIENT_LOG" || true)" -gt "$clicks" ] && break
    sleep 1
  done
  [ "$(grep -c -- "screen button clicked on $1" "$CLIENT_LOG" || true)" -gt "$clicks" ] \
    || { echo "the UI demo button on the $1 screen did not react to a click" >&2; exit 1; }
  sleep 2
  client_shot "$2-clicked"
  client_click 604 423           # the demo's Close button: back to the screen it was opened from
  wait_client 'ui-demo: click close' 20
  sleep 1
}

before=$(hooks_count PAUSE)
client_key Escape
hooks_wait_build PAUSE "$before"
sleep 1
hooks_exercise PAUSE 50-screen-hooks-pause
before=$(hooks_count OPTIONS)
hooks_click PAUSE "Options"
hooks_wait_build OPTIONS "$before"
sleep 1
hooks_exercise OPTIONS 51-screen-hooks-options
client_key Escape               # the options screen returns to the pause menu
sleep 2
client_key Escape               # and the pause menu to the world
sleep 2
echo "STEPS: screen hooks on the pause menu and the options screen: button present, clear of vanilla widgets, clickable"

screen_hooks_title() {
  local before; before=$(hooks_count TITLE)
  client_key Escape             # closes the Mods screen the previous steps left open: the title screen is rebuilt
  hooks_wait_build TITLE "$before"
  sleep 1
  hooks_exercise TITLE 52-screen-hooks-title
  before=$(hooks_count OPTIONS)
  hooks_click TITLE "Options"
  hooks_wait_build OPTIONS "$before"
  sleep 1
  hooks_exercise OPTIONS 53-screen-hooks-options-from-title
  client_key Escape
  sleep 2
  echo "STEPS: screen hooks on the title screen (and the options screen from it): button present, clear of vanilla widgets, clickable"
}
