#!/usr/bin/env bash
# Real-server proof of the per-world mod-set record ("this world last ran with a different mod set").
# Starts a local loopback 26.3 server three times on one fresh world: (1) first run records, (2) same mods are
# silent, (3) one mod jar added is reported; then checks the record lives in arbor-data/world-mod-sets/ and that
# the world folder holds nothing of Arbor. Stops the servers it started (by PID).
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> scripts/test-world-modset.sh
# Options: ARBOR_PORT (default 25591), ARBOR_SERVER_DIR (default a fresh temp folder, removed afterwards).
set -euo pipefail
cd "$(dirname "$0")/.."
REPO="$PWD"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars
export ARBOR_AGENT="$REPO/build/jars/arbor-agent.jar"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-modset.XXXXXX")"
DIR="${ARBOR_SERVER_DIR:-$WORK/server}"
trap 'arbor_cleanup; [ -n "${ARBOR_SERVER_DIR:-}" ] || rm -rf "$WORK"' EXIT
trap 'exit 143' TERM INT
mkdir -p "$DIR"
EULA_FILE="${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}"
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$DIR/eula.txt"; fi
arbor_prepare_dir "$DIR" "$PORT" 1
cp build/jars/hello-arbor.jar "$DIR/mods/"
cd "$DIR"

run_once() { # label: start, wait until started, stop
  start_server "$DIR/console-$1.log"
  wait_for 'Done (' 240
  wait_for 'mod set' 60   # logged just after Done, when initServer returns
  echo "--- run $1: the Arbor lines about the world's mod set"
  grep -E 'mod set' "$DIR/console-$1.log" | sed 's/^/    /'
  stop_server
}

run_once 1
expect 'world "world": mod set recorded' "$DIR/console-1.log" 'first run records'
run_once 2
expect 'world "world": same mod set as its last run' "$DIR/console-2.log" 'unchanged mods are silent'
! grep -q 'WARNING: World' "$DIR/console-2.log" || { echo "FAIL: a warning for an unchanged mod set" >&2; exit 1; }
python3 -I - "$DIR/mods/extra-mod.jar" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w") as z:
    z.writestr("README.txt", "a jar that is not a mod: only the file set matters to the record")
PY
run_once 3
expect 'WARNING: World "world" last ran with a different mod set.*1 added \(extra-mod\)' "$DIR/console-3.log" 'an added jar is reported'
test -f "$DIR/arbor-data/world-mod-sets/world.json" || { echo "FAIL: no record file" >&2; exit 1; }
test -f "$DIR/arbor-data/world-mod-sets/world.previous.json" || { echo "FAIL: no previous record" >&2; exit 1; }
if grep -rIl 'arbor' "$DIR/world" 2>/dev/null | grep -v '/logs/' | grep -q .; then
  echo "FAIL: something mentioning arbor is inside the world folder" >&2; grep -rIl 'arbor' "$DIR/world" >&2; exit 1
fi
echo "--- the record (arbor-data/world-mod-sets/world.json)"; cat "$DIR/arbor-data/world-mod-sets/world.json"
echo "PASS: world mod-set record: first run, same set, added jar reported; nothing written into the world folder"
