#!/usr/bin/env bash
# Real-client proof of the per-world mod-set warning in a SINGLE-PLAYER world: the real, unmodified 26.3 client with
# the Arbor agent on a private virtual display opens a copy of a world three times ("ArborWorld", quick play): first
# run records, second is silent, third has one more mod jar and warns. Screenshots the chat line and toast. Needs the
# same client files as scripts/run-test-client.sh and a world folder to copy (ARBOR_WORLD_SRC, for example the world/ of
# a test server that ran once).
#   JAVA_HOME=<jdk 25> ARBOR_WORLD_SRC=<world folder> scripts/test-client-world-modset.sh
# Options: ARBOR_DISPLAY (default :91), ARBOR_SHOTS (screenshot folder, default build/client-shots).
set -euo pipefail
cd "$(dirname "$0")/.."
REPO="$PWD"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${ARBOR_WORLD_SRC:?set ARBOR_WORLD_SRC to a world folder to copy}"
DL="${ARBOR_DL:-/root/scratch/arbor-dl}"
DISPLAY_NUM="${ARBOR_DISPLAY:-:91}"
for f in "$DL/client/client.jar" "$DL/26.3.json" "$ARBOR_WORLD_SRC/level.dat"; do
  [ -f "$f" ] || { echo "missing $f" >&2; exit 1; }
done
ASSET_INDEX=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["assetIndex"]["id"])' "$DL/26.3.json")
[ ! -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] || { echo "display $DISPLAY_NUM is in use; set ARBOR_DISPLAY" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-client-ws.XXXXXX")"
GAME="$WORK/game"
SHOTS="${ARBOR_SHOTS:-$REPO/build/client-shots}"
mkdir -p "$GAME/mods" "$GAME/saves" "$SHOTS"
cp -r "$ARBOR_WORLD_SRC" "$GAME/saves/ArborWorld"
cp build/jars/hello-arbor-client.jar "$GAME/mods/"
cat > "$GAME/options.txt" <<'EOF'
onboardAccessibility:false
skipMultiplayerWarning:true
joinedFirstServer:true
tutorialStep:none
narrator:0
renderDistance:2
simulationDistance:5
maxFps:30
enableVsync:false
pauseOnLostFocus:false
fullscreen:false
realmsNotifications:false
soundCategory_master:0.0
preferredGraphicsBackend:"opengl"
EOF
export ARBOR_AGENT="$REPO/build/jars/arbor-agent.jar"
CLIENT_PID="" XVFB_PID=""
cleanup() {
  if [ -n "$CLIENT_PID" ]; then kill "$CLIENT_PID" 2>/dev/null || true; fi
  if [ -n "$XVFB_PID" ]; then kill "$XVFB_PID" 2>/dev/null || true; fi
  [ -z "$WORK" ] || rm -rf "$WORK"
}
trap cleanup EXIT
trap 'exit 143' TERM INT
export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe
Xvfb "$DISPLAY_NUM" -screen 0 1024x640x24 -nolisten tcp > "$WORK/xvfb.log" 2>&1 &
XVFB_PID=$!
for _ in $(seq 1 20); do [ -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] && break; sleep 0.5; done
export DISPLAY="$DISPLAY_NUM"
CP="$DL/client/client.jar:$(ls "$DL"/client/libs/*.jar | tr '\n' ':')"
UUID=$(python3 -I -c 'import hashlib,sys,uuid; h=bytearray(hashlib.md5(b"OfflinePlayer:"+sys.argv[1].encode()).digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))' ArborDev)
AGENT_ARG=$(python3 -I "$REPO/dist/arbor-launcher-args.py" --raw "$REPO/build/jars" --game-dir "$GAME" 2>/dev/null)
CLIENT_LOG="$GAME/client.log"

wait_client() { # pattern seconds
  for _ in $(seq 1 "$2"); do
    grep -q -- "$1" "$CLIENT_LOG" && return 0
    kill -0 "$CLIENT_PID" 2>/dev/null || { echo "client exited early" >&2; tail -40 "$CLIENT_LOG" >&2; exit 1; }
    sleep 1
  done
  echo "timed out waiting for (client): $1" >&2; tail -40 "$CLIENT_LOG" >&2; exit 1
}
shot() { import -window root "$SHOTS/$1.png" && echo "screenshot: $SHOTS/$1.png"; }
stop_client() {
  kill "$CLIENT_PID" 2>/dev/null || true
  for _ in $(seq 1 30); do kill -0 "$CLIENT_PID" 2>/dev/null || break; sleep 1; done
  kill -9 "$CLIENT_PID" 2>/dev/null || true
  CLIENT_PID=""
}
play() {
  : > "$CLIENT_LOG"
  ( cd "$GAME" && exec "$JAVA_HOME/bin/java" -Xmx3G -XX:StackShadowPages=32 --enable-native-access=ALL-UNNAMED \
    --add-exports java.base/jdk.internal.misc=ALL-UNNAMED \
    -Dorg.lwjgl.system.SharedLibraryExtractPath="$GAME/natives" -Djna.tmpdir="$GAME/natives/jna" \
    -Dio.netty.native.workdir="$GAME/natives/netty" \
    "$AGENT_ARG" -cp "$CP" net.minecraft.client.main.Main \
    --username ArborDev --uuid "$UUID" --accessToken 0 --version 26.3 --versionType release \
    --gameDir "$GAME" --assetsDir "$DL/assets" --assetIndex "$ASSET_INDEX" \
    --width 854 --height 480 --quickPlaySingleplayer ArborWorld > "$CLIENT_LOG" 2>&1 ) &
  CLIENT_PID=$!
}

echo "== run 1: first open of the world with the current mods"
play
wait_client 'world "ArborWorld": mod set recorded' 400
sleep 4; shot world-modset-1-first-run
stop_client
echo "== run 2: opened again, nothing changed"
play
wait_client 'world "ArborWorld": same mod set as its last run' 400
stop_client
echo "== run 3: one more mod jar"
python3 -I - "$GAME/mods/extra-mod.jar" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w") as z:
    z.writestr("README.txt", "a jar that is not a mod: only the file set matters to the record")
PY
play
wait_client 'WARNING: World "ArborWorld" last ran with a different mod set' 400
sleep 2; shot world-modset-2-changed
grep -E 'mod set' "$CLIENT_LOG" | sed 's/^/    /'
stop_client
test -f "$GAME/arbor-data/world-mod-sets/ArborWorld.json" || { echo "FAIL: no record" >&2; exit 1; }
if grep -rIl 'arbor' "$GAME/saves/ArborWorld" 2>/dev/null | grep -q .; then echo "FAIL: arbor data inside the world" >&2; exit 1; fi
echo "PASS: single-player world mod-set warning (client): first run, same set, changed set; nothing written into the world"
