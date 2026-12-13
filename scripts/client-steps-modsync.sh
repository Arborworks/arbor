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
