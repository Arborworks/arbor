# Real-client proof of the mod set handshake (docs/mod-set-sync.md), for scripts/run-test-client.sh:
#   ARBOR_SERVER_CLIENT_MODS="<jars>" ARBOR_CLIENT_MODS="<other jars>" ARBOR_CLIENT_STEPS=scripts/client-steps-modsync.sh \
#     [MODSYNC_EXPECT='missing a; different b; extra c'] scripts/run-test-client.sh
# Sourced once the player is in the world. The server's client-mods/ folder and the client's mods/ folder differ in
# the way MODSYNC_EXPECT says (the diff summary, same text on both sides); a matching client sets MODSYNC_EXPECT=same.
: "${MODSYNC_EXPECT:?set MODSYNC_EXPECT to the diff summary both sides must log (or 'same mods')}"
MODSYNC_POLICY=${ARBOR_MODSYNC_POLICY:-warn}
wait_client "modsync: server mod set fp [0-9a-f]\{12\}, this client fp [0-9a-f]\{12\}, policy ${MODSYNC_POLICY:-warn}: $MODSYNC_EXPECT" 30
wait_for "modsync: ArborDev: $MODSYNC_EXPECT" 30
grep -- 'modsync:' "$SERVER_LOG" | sed 's/^/server: /'
grep -- 'modsync:' "$CLIENT_LOG" | sed 's/^/client: /'
# The server console's /arbor fingerprint prints the code the server logged at start
echo 'arbor fingerprint' >&3
wait_for 'arbor: client mod set fingerprint [0-9a-f]\{12\} (. mod(s) in client-mods/, policy ' 20
grep -- 'arbor: client mod set fingerprint' "$SERVER_LOG" | sed 's/^/server: /'
# Policy require: a client missing or differing from the server's set is removed after the grace period
if [ "${MODSYNC_POLICY:-warn}" = require ] && [ "$MODSYNC_EXPECT" != "same mods" ]; then
  wait_for "modsync: ArborDev: $MODSYNC_EXPECT" 5
  wait_for 'network: removing ArborDev: This server requires its mod set: ' 40
  sleep 3
  client_shot 02-removed-by-require
fi
# The server's download endpoint (ARBOR_MODSYNC_HTTP_PORT): the message, a jar by hash, and nothing else
if [ -n "${ARBOR_MODSYNC_HTTP_PORT:-}" ]; then
  base="http://127.0.0.1:$ARBOR_MODSYNC_HTTP_PORT"
  wait_for "modsync: serving [0-9]* client mod(s) at http://127.0.0.1:$ARBOR_MODSYNC_HTTP_PORT/modset.txt" 5
  msg=$(curl -fsS "$base/modset.txt")
  printf '%s\n' "$msg" | sed 's/^/http: /'
  printf '%s\n' "$msg" | grep -q "^http :$ARBOR_MODSYNC_HTTP_PORT$" || { echo "modset.txt does not name the endpoint" >&2; exit 1; }
  sha=$(printf '%s\n' "$msg" | awk '$1 == "mod" && $2 == "config-demo" { print $4 }')
  [ -n "$sha" ] || { echo "config-demo is not in modset.txt" >&2; exit 1; }
  got=$(curl -fsS "$base/mods/$sha.jar" | sha256sum | cut -d' ' -f1)
  [ "$got" = "$sha" ] || { echo "served jar hash $got is not $sha" >&2; exit 1; }
  echo "http: GET /mods/$sha.jar -> $got (matches)"
  for bad in "/mods/$(printf '0%.0s' $(seq 64)).jar" "/mods/config-demo.jar" "/mods/../server.properties" "/"; do
    code=$(curl -s -o /dev/null -w '%{http_code}' --path-as-is "$base$bad")
    [ "$code" = 404 ] || { echo "GET $bad answered $code, expected 404" >&2; exit 1; }
    echo "http: GET $bad -> 404"
  done
  wait_for 'modsync: served config-demo' 5
fi
