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
# Modes: `folder` (default: the server's client-mods/ folder), `pack` (the server's set comes from an Arborworks/pack pack
# file and lock, jars verified against the lock), `feed` (from a published latest.json; the jars are downloaded from the feed's
# own urls, not the game server), `title` (policy require removes the client; the fix is accepted from the title screen).
# ARBOR_PACK_TOOL=<path to the pack CLI> builds the pack with the real tool instead of scripts/make-test-pack.py.
# Options (environment): ARBOR_PORT (default 25591), ARBOR_DISPLAY (:91), ARBOR_MODSYNC_HTTP_PORT (25595), ARBOR_SHOTS.
set -euo pipefail
cd "$(dirname "$0")/.."
MODE="${1:-folder}"
case "$MODE" in folder|pack|feed|title) ;; *) echo "mode must be folder, pack, feed or title" >&2; exit 1;; esac
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
export ARBOR_PORT="${ARBOR_PORT:-25591}" ARBOR_DISPLAY="${ARBOR_DISPLAY:-:91}" ARBOR_PACK_PORT="${ARBOR_PACK_PORT:-$((ARBOR_PORT + 1000))}"
export ARBOR_MODSYNC_HTTP_PORT="${ARBOR_MODSYNC_HTTP_PORT:-25595}"
[ -f build/jars/arbor-agent.jar ] && [ -f build/test-mods/svc-provider.jar ] && [ -f build/client-test-mods/config-demo.jar ] || ./gradlew -q jars testMods clientTestMods
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-fix.XXXXXX")"
export ARBOR_CLIENT_DIR="$WORK/game" ARBOR_SHOTS="${ARBOR_SHOTS:-$PWD/build/modsync-shots}"
mkdir -p "$ARBOR_CLIENT_DIR" "$ARBOR_SHOTS"
cp build/jars/hello-arbor-client.jar "$WORK/hello-arbor-client.jar"
python3 -I -c 'import sys, zipfile; z = zipfile.ZipFile(sys.argv[1], "a"); z.writestr("rebuilt.txt", "same version, other file"); z.close()' "$WORK/hello-arbor-client.jar"
FEED_PID=""
trap '[ -z "$FEED_PID" ] || kill "$FEED_PID" 2>/dev/null || true; [ "${ARBOR_KEEP:-}" = 1 ] || rm -rf "$WORK"' EXIT
STEPS=scripts/client-steps-modsync-fix.sh POLICY=warn
if [ "$MODE" = folder ] || [ "$MODE" = title ]; then
  export ARBOR_SERVER_CLIENT_MODS="build/jars/hello-arbor-client.jar build/client-test-mods/config-demo.jar"
else
  FEED_PORT="${ARBOR_FEED_PORT:-$((ARBOR_PORT + 6))}"
  if [ -n "${ARBOR_PACK_TOOL:-}" ]; then # the real pack tool
    mkdir -p "$WORK/pack-src" && cp build/jars/hello-arbor-client.jar build/client-test-mods/config-demo.jar "$WORK/pack-src/"
    (cd "$WORK/pack-src" && "$ARBOR_PACK_TOOL" init smp >/dev/null && "$ARBOR_PACK_TOOL" add --side client hello-arbor-client.jar config-demo.jar >/dev/null \
      && "$ARBOR_PACK_TOOL" lock >/dev/null && "$ARBOR_PACK_TOOL" publish site/ --base-url "http://127.0.0.1:$FEED_PORT/" >/dev/null)
    export ARBOR_SERVER_PACK_DIR="$WORK/pack-src"
    SITE="$WORK/pack-src/site"
  else
    python3 -I scripts/make-test-pack.py "$WORK/pack" build/jars/hello-arbor-client.jar build/client-test-mods/config-demo.jar \
      --site "$WORK/site" --base-url "http://127.0.0.1:$FEED_PORT/" > /dev/null
    export ARBOR_SERVER_PACK_DIR="$WORK/pack"
    SITE="$WORK/site"
  fi
  if [ "$MODE" = feed ]; then
    unset ARBOR_SERVER_PACK_DIR ARBOR_MODSYNC_HTTP_PORT
    python3 -I -u -m http.server "$FEED_PORT" --bind 127.0.0.1 --directory "$SITE" > "$WORK/feed.log" 2>&1 &
    FEED_PID=$!
    export ARBOR_MODSYNC_PACK_FEED="http://127.0.0.1:$FEED_PORT/latest.json" MODSYNC_FEED_LOG="$WORK/feed.log"
    sleep 1
  fi
fi
[ "$MODE" != title ] || { STEPS=scripts/client-steps-modsync-title.sh; POLICY=require; }

echo "== launch 1: join, open the fix, accept it"
ARBOR_CLIENT_MODS="$WORK/hello-arbor-client.jar build/test-mods/svc-provider.jar" ARBOR_MODSYNC_POLICY="$POLICY" \
  MODSYNC_EXPECT='missing config-demo; different hello-arbor-client; extra svc-provider' \
  ARBOR_CLIENT_STEPS="$STEPS" scripts/run-test-client.sh
[ -f "$ARBOR_CLIENT_DIR/mods-staged/pending.json" ] || { echo "no pending slot after launch 1" >&2; exit 1; }
[ "$(ls "$ARBOR_CLIENT_DIR/mods" | tr '\n' ' ')" = "hello-arbor-client.jar svc-provider.jar " ] || { echo "mods/ changed while the game was running" >&2; exit 1; }
echo "staged: $(ls "$ARBOR_CLIENT_DIR"/mods-staged/*/ | tr '\n' ' ')"

echo "== launch 2: the staged set is applied before the mods load; the handshake matches"
ARBOR_CLIENT_KEEP_MODS=1 ARBOR_MODSYNC_POLICY=require MODSYNC_EXPECT='same mods' \
  ARBOR_CLIENT_STEPS=scripts/client-steps-modsync-applied.sh scripts/run-test-client.sh
echo "mods/ after: $(ls "$ARBOR_CLIENT_DIR/mods" | tr '\n' ' ')"
echo "mods-disabled/: $(ls "$ARBOR_CLIENT_DIR"/mods-disabled/*/ | tr '\n' ' ')"
echo "modsync fix (end to end, $MODE): PASS"
