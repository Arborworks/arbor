#!/usr/bin/env bash
# End to end, on the REAL 26.3 client and a real server (docs/mod-set-sync.md): a client whose mods differ from the
# server's joins, accepts the one-click fix, relaunches, and now matches.
#
#   JAVA_HOME=<jdk 25> scripts/test-modsync-fix.sh
#
# Server: client-mods/ = hello-arbor-client + config-demo, download endpoint on loopback. Client: a rebuilt
# hello-arbor-client (same version, other file) and an extra svc-provider; no config-demo. Launch 1 opens the Mods screen
# and the match screen and clicks "Download and apply at next launch" with "move my extra mods aside" ticked; launch 2
# (same game directory) applies the staged set before any mod loads, and the handshake says "same mods".
# Options (environment): ARBOR_PORT (default 25591), ARBOR_DISPLAY (:91), ARBOR_MODSYNC_HTTP_PORT (25595), ARBOR_SHOTS.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
export ARBOR_PORT="${ARBOR_PORT:-25591}" ARBOR_DISPLAY="${ARBOR_DISPLAY:-:91}" ARBOR_PACK_PORT="${ARBOR_PACK_PORT:-$((ARBOR_PORT + 1000))}"
export ARBOR_MODSYNC_HTTP_PORT="${ARBOR_MODSYNC_HTTP_PORT:-25595}"
[ -f build/jars/arbor-agent.jar ] && [ -f build/test-mods/svc-provider.jar ] && [ -f build/client-test-mods/config-demo.jar ] || ./gradlew -q jars testMods clientTestMods
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-fix.XXXXXX")"
trap '[ "${ARBOR_KEEP:-}" = 1 ] || rm -rf "$WORK"' EXIT
export ARBOR_CLIENT_DIR="$WORK/game" ARBOR_SHOTS="${ARBOR_SHOTS:-$PWD/build/modsync-shots}"
mkdir -p "$ARBOR_CLIENT_DIR" "$ARBOR_SHOTS"
cp build/jars/hello-arbor-client.jar "$WORK/hello-arbor-client.jar"
python3 -I -c 'import sys, zipfile; z = zipfile.ZipFile(sys.argv[1], "a"); z.writestr("rebuilt.txt", "same version, other file"); z.close()' "$WORK/hello-arbor-client.jar"
export ARBOR_SERVER_CLIENT_MODS="build/jars/hello-arbor-client.jar build/client-test-mods/config-demo.jar"

echo "== launch 1: join, open the fix, accept it"
ARBOR_CLIENT_MODS="$WORK/hello-arbor-client.jar build/test-mods/svc-provider.jar" ARBOR_MODSYNC_POLICY=warn \
  MODSYNC_EXPECT='missing config-demo; different hello-arbor-client; extra svc-provider' \
  ARBOR_CLIENT_STEPS=scripts/client-steps-modsync-fix.sh scripts/run-test-client.sh
[ -f "$ARBOR_CLIENT_DIR/mods-staged/pending.json" ] || { echo "no pending slot after launch 1" >&2; exit 1; }
[ "$(ls "$ARBOR_CLIENT_DIR/mods" | tr '\n' ' ')" = "hello-arbor-client.jar svc-provider.jar " ] || { echo "mods/ changed while the game was running" >&2; exit 1; }
echo "staged: $(ls "$ARBOR_CLIENT_DIR"/mods-staged/*/ | tr '\n' ' ')"

echo "== launch 2: the staged set is applied before the mods load; the handshake matches"
ARBOR_CLIENT_KEEP_MODS=1 ARBOR_MODSYNC_POLICY=require MODSYNC_EXPECT='same mods' \
  ARBOR_CLIENT_STEPS=scripts/client-steps-modsync-applied.sh scripts/run-test-client.sh
echo "mods/ after: $(ls "$ARBOR_CLIENT_DIR/mods" | tr '\n' ' ')"
echo "mods-disabled/: $(ls "$ARBOR_CLIENT_DIR"/mods-disabled/*/ | tr '\n' ' ')"
echo "modsync fix (end to end): PASS"
