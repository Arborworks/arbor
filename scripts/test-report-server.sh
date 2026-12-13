#!/usr/bin/env bash
# Real-server proof of /arbor report: starts a local loopback 26.3 server, plants an address, a secret and an e-mail
# in the log and a config file, runs `arbor report` in the console, unpacks the zip and requires that none of the
# planted values (nor the OS user name or home folder) is inside while the expected files are. Stops its server by PID.
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> scripts/test-report-server.sh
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
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-report.XXXXXX")"
DIR="${ARBOR_SERVER_DIR:-$WORK/server}"
trap 'arbor_cleanup; [ -n "${ARBOR_SERVER_DIR:-}" ] || rm -rf "$WORK"' EXIT
trap 'exit 143' TERM INT
mkdir -p "$DIR"
EULA_FILE="${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}"
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$DIR/eula.txt"; fi
arbor_prepare_dir "$DIR" "$PORT" 1
cp build/jars/hello-arbor.jar "$DIR/mods/"
printf 'contact=owner@example.com\napi_key=SECRETXYZ123\nnote=fine\n' > "$DIR/config/planted.properties"
printf '[{"uuid":"123e4567-e89b-12d3-a456-426614174000","name":"Steve77","level":4,"bypassesPlayerLimit":false}]' > "$DIR/ops.json"
printf 'Steve77.fly=true\n' > "$DIR/config/arbor-permissions.properties"
cd "$DIR"
start_server "$DIR/console.log"
wait_for 'Done (' 240
wait_for 'server started; hello from arbor' 60
echo 'say reach me at 198.51.100.7 as Steve77' >&3
wait_for '198.51.100.7' 20
echo 'arbor report' >&3
wait_for 'report saved to arbor-reports/arbor-report-' 60
grep 'report saved' "$DIR/console.log" | sed 's/^/    /'
stop_server
ZIP="$(ls "$DIR"/arbor-reports/arbor-report-*.zip | tail -1)"
OUT="${ARBOR_REPORT_OUT:-$WORK/unpacked}"
mkdir -p "$OUT"
python3 -I -c 'import sys,zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$ZIP" "$OUT"
echo "--- report contents"; (cd "$OUT" && find . -type f | sort)
for want in manifest.txt mods.txt environment.txt logs/latest.log config/planted.properties; do
  [ -f "$OUT/$want" ] || { echo "FAIL: $want missing from the report" >&2; exit 1; }
done
[ ! -f "$OUT/config/arbor-permissions.properties" ] || { echo "FAIL: the permissions file (player names) was included" >&2; exit 1; }
for secret in 198.51.100.7 SECRETXYZ123 owner@example.com Steve77 "$(id -un)" "$HOME" "$DIR"; do
  if grep -rqF -- "$secret" "$OUT"; then echo "FAIL: '$secret' is inside the report" >&2; grep -rnF -- "$secret" "$OUT" | head -3 >&2; exit 1; fi
done
grep -q '<ip>' "$OUT/logs/latest.log" || { echo "FAIL: no <ip> placeholder in the log" >&2; exit 1; }
grep -q 'api_key=<removed>' "$OUT/config/planted.properties" || { echo "FAIL: secret not replaced in the config" >&2; exit 1; }
echo "--- manifest.txt"; cat "$OUT/manifest.txt"
echo "--- mods.txt"; cat "$OUT/mods.txt"
echo "--- log lines with placeholders"; grep -E '<(ip|player-1|user|game-dir|email)>' "$OUT/logs/latest.log" | head -5
echo "PASS: /arbor report: zip written, planted address/secret/e-mail/player/user/folder all removed"
