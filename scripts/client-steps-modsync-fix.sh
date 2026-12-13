# Real-client proof of the mod set fix screen (docs/mod-set-sync.md), launch 1 of scripts/test-modsync-fix.sh:
# the client joined a server whose client mod set differs; this opens the Mods screen, the match screen, and clicks the
# one-click fix. Mouse coordinates are for the harness window (Xvfb 1024x640, game window 854x480 at 85,80, GUI scale 2).
client_click() { xdotool mousemove "$1" "$2"; sleep 0.5; xdotool click 1; }
MODSYNC_POLICY=${ARBOR_MODSYNC_POLICY:-warn}
wait_client "modsync: server mod set fp" 30
wait_client '\[CHAT\] .*\[Arbor\] This server.s mods differ from yours' 30
sleep 2
client_shot 30-chat-hint
client_key Escape
sleep 2
client_click 153 108
wait_client 'mods screen: ' 20
sleep 2
client_shot 31-mods-screen-differs
client_click "${MODSYNC_MATCH_X:-510}" "${MODSYNC_MATCH_Y:-341}"
wait_client 'modsync: match screen opened: ' 20
sleep 2
client_shot 32-match-screen
client_click 233 442   # "Also move my extra mods aside"
sleep 1
client_shot 33-match-screen-exact
client_click 430 487   # "Download and apply at next launch"
wait_client 'modsync: staged 2 mod(s) in mods-staged/' 60
sleep 2
client_shot 34-staged
if [ -n "${MODSYNC_FEED_LOG:-}" ]; then
  # the server's set came from a published feed: the jars were fetched from the feed's own (mirror) urls, not the game server
  for _ in $(seq 1 10); do grep -q 'GET /mods/.*\.jar' "$MODSYNC_FEED_LOG" && break; sleep 1; done
  { grep 'GET /mods/' "$MODSYNC_FEED_LOG" || true; } | sed 's/^/feed host: /'
  [ "$(grep -c 'GET /mods/.*\.jar HTTP/1.[01]" 200' "$MODSYNC_FEED_LOG")" -ge 2 ] || { echo "the feed host did not serve both jars" >&2; exit 1; }
else
  wait_for 'modsync: served config-demo' 10
  wait_for 'modsync: served hello-arbor-client' 10
fi
