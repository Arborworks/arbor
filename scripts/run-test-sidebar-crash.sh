#!/usr/bin/env bash
# Proof that Arbor's shared sidebar objective never outlives a crash (1.0 audit finding 7, docs/audit-1.0.md):
#   1. hello-arbor shows a sidebar (/arborside), the world is saved while it shows (save-all flush), then the
#      server is killed with SIGKILL, so the server_stopping cleanup never runs and scoreboard.dat keeps it
#   2. the next start removes it before any mod runs ("removed the sidebar objective arbor_sidebar ...") and
#      the game lists no such objective
#   3. a clean stop then leaves a world whose scoreboard.dat does not name it, and the plain game loads that world
# Usage: JAVA_HOME=<jdk 25> MC_SERVER_JAR=<server jar> ARBOR_PORT=<port> ARBOR_SERVER_DIR=<folder with eula.txt> \
#   scripts/run-test-sidebar-crash.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/hello-arbor.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 0
rm -rf "$DIR/world" "$DIR/arbor-data"; rm -f "$DIR"/mods/*.jar
cp build/jars/hello-arbor.jar "$DIR/mods/"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
cd "$DIR"
trap 'arbor_cleanup' EXIT
has_objective() { python3 -I -c 'import gzip,sys; sys.exit(0 if b"arbor_sidebar" in gzip.open(sys.argv[1]).read() else 1)' "$1"; }

start_server console1.log
wait_for 'Done (' 240
echo "arborside crash test line" >&3
wait_for 'sidebar set with line "crash test line"' 30
echo "save-all flush" >&3
wait_for 'Saved the game' 60
SB="$(find world -name 'scoreboard*.dat' -not -name '*_old*' | head -1)"   # world/data/... (path differs by version)
[ -n "$SB" ] && [ -f "$SB" ] && has_objective "$SB" || { echo "FAIL: the saved scoreboard does not hold the sidebar (setup)" >&2; exit 1; }
echo "proof (setup): a save while the sidebar shows writes arbor_sidebar into $SB"
kill -9 "$PID"; wait "$PID" 2>/dev/null || true; exec 3>&-; rm -f console.in; PID=""
echo "proof (setup): the server was killed (SIGKILL), its stopping cleanup never ran"

start_server console2.log
wait_for 'removed the sidebar objective arbor_sidebar left in the world by a run that did not stop cleanly' 240
wait_for 'Done (' 240
echo "scoreboard objectives list" >&3
wait_for 'There are no objectives\|There is no objective\|no objectives' 30
echo "proof: the next start removed the left-over objective before any mod ran; the game lists none"
stop_server
! has_objective "$SB" || { echo "FAIL: scoreboard.dat still names arbor_sidebar after a clean stop" >&2; exit 1; }
echo "proof: after a clean stop the world's scoreboard.dat does not name arbor_sidebar"

start_server_vanilla console3.log
wait_for 'Done (' 240
echo "scoreboard objectives list" >&3
wait_for 'There are no objectives\|There is no objective\|no objectives' 30
stop_server
echo "sidebar crash: PASS (left-over objective removed at start; clean world for the plain game)"
