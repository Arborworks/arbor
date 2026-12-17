#!/usr/bin/env bash
# Runs the REAL, unmodified 26.3 client with the Arbor agent on a private virtual display (Xvfb, Mesa
# software OpenGL), joined to a local loopback test server, and waits for proof lines on both sides.
# Then stops the client and the server it started (by PID) and leaves screenshots.
#
#   JAVA_HOME=<jdk 25> scripts/run-test-client.sh
#
# Needs the client files under ARBOR_DL (default /root/scratch/arbor-dl): client/client.jar,
# client/libs (incl. natives-linux jars), assets/ and 26.3.json. Get them with
#   python3 -I scripts/fetch-client-files.py
# The player is the offline dev user ArborDev (no Microsoft login; the test server runs in offline
# mode on 127.0.0.1 only). Nothing is copied into this repo; the game jars are never modified.
#
# Options (environment): ARBOR_PORT (server, default 25591), ARBOR_DISPLAY (default: the first free one from :91),
# ARBOR_CLIENT_DIR (game dir; default a fresh temp folder, deleted afterwards unless ARBOR_KEEP=1),
# ARBOR_SERVER_DIR (default a fresh temp folder), ARBOR_SHOTS (screenshot folder, default the game dir),
# ARBOR_CLIENT_MODS (extra client mod jars, space separated), ARBOR_SERVER_MODS (extra server mod jars),
# ARBOR_PACK_ZIP (a resource pack zip served instead of the test pack),
# ARBOR_HELLO (default 1; 0 leaves out the hello-arbor example mods, so screenshots show only your mods and
# the checks wait for Arbor's own join and network lines instead of the example mods' proofs),
# ARBOR_SERVER_PACK_DIR, ARBOR_MODSYNC_PACK_FEED (see below),
# ARBOR_CLIENT_KEEP_MODS (1: do not copy any mod into the client's mods/ folder; for a second launch of ARBOR_CLIENT_DIR),
# ARBOR_SERVER_CLIENT_MODS (jars for the server's client-mods/ folder: the set a client is expected to run, see
# docs/mod-set-sync.md), ARBOR_MODSYNC_POLICY (allow|warn|require, written to the server's config/arbor-modsync.properties),
# ARBOR_MODSYNC_HTTP_PORT (the server's download endpoint on 127.0.0.1:<port>),
# ARBOR_CLIENT_STEPS (a script sourced once the player is in the world; it can use the helpers below,
# e.g. `client_key F8`, `client_shot name`, `wait_client 'pattern' 30`, `wait_for 'pattern' 30` (server)).
# ARBOR_TITLE_ONLY=1: no server and no join; the client stays on the title screen, the script waits for the
# title screen's Arbor lines, takes 01-title.png, sources ARBOR_CLIENT_STEPS (the helpers above, except the
# server ones) and stops the client. Used for the tree theme screenshots (docs/theme.md), e.g. with
# ARBOR_THEME=off (writes config/arbor.properties theme=false before the start).
set -euo pipefail
# A relative ARBOR_CLIENT_STEPS is relative to where this script was started.
[ -z "${ARBOR_CLIENT_STEPS:-}" ] || ARBOR_CLIENT_STEPS="$(realpath "$ARBOR_CLIENT_STEPS")"
cd "$(dirname "$0")/.."
REPO="$PWD"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
DL="${ARBOR_DL:-/root/scratch/arbor-dl}"
PORT="${ARBOR_PORT:-25591}"
export MC_SERVER_JAR="${MC_SERVER_JAR:-$DL/jar/server.jar}"
source scripts/test-server-lib.sh
DISPLAY_NUM="${ARBOR_DISPLAY:-$(arbor_free_display)}" || { echo "no free X display from :91 to :190" >&2; exit 1; }
[ "${ARBOR_TITLE_ONLY:-}" != 1 ] || export ARBOR_CLIENT_PACK=0

for f in "$DL/client/client.jar" "$DL/26.3.json" "$MC_SERVER_JAR"; do
  [ -f "$f" ] || { echo "missing $f" >&2; exit 1; }
done
ls "$DL"/client/libs/*natives-linux*.jar >/dev/null 2>&1 \
  || { echo "no natives in $DL/client/libs; run python3 -I scripts/fetch-client-files.py" >&2; exit 1; }
ASSET_INDEX=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["assetIndex"]["id"])' "$DL/26.3.json")
[ -f "$DL/assets/indexes/$ASSET_INDEX.json" ] || { echo "no assets; run scripts/fetch-client-files.py" >&2; exit 1; }
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ ! -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] || { echo "display $DISPLAY_NUM is in use; set ARBOR_DISPLAY" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars

WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-client.XXXXXX")"
SERVER_DIR="${ARBOR_SERVER_DIR:-$WORK/server}"
GAME="${ARBOR_CLIENT_DIR:-$WORK/game}"
SHOTS="${ARBOR_SHOTS:-$GAME/screenshots-arbor}"
mkdir -p "$SERVER_DIR" "$GAME/mods" "$SHOTS"
EULA_FILE="${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}"
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$SERVER_DIR/eula.txt"; fi

# Server: the example server mod (+ extras), offline mode, creative, loopback.
arbor_prepare_dir "$SERVER_DIR" "$PORT" 1
rm -f "$SERVER_DIR"/mods/*.jar
HELLO="${ARBOR_HELLO:-1}"
[ "$HELLO" = 0 ] || cp build/jars/hello-arbor.jar "$SERVER_DIR/mods/"
for j in ${ARBOR_SERVER_MODS:-}; do cp "$j" "$SERVER_DIR/mods/"; done
if [ -n "${ARBOR_SERVER_CLIENT_MODS:-}" ]; then
  mkdir -p "$SERVER_DIR/client-mods"
  for j in $ARBOR_SERVER_CLIENT_MODS; do cp "$j" "$SERVER_DIR/client-mods/"; done
fi
if [ -n "${ARBOR_MODSYNC_POLICY:-}" ]; then
  mkdir -p "$SERVER_DIR/config"
  printf 'policy=%s\n' "$ARBOR_MODSYNC_POLICY" >> "$SERVER_DIR/config/arbor-modsync.properties"
fi
# ARBOR_SERVER_PACK_DIR: a pack folder (arbor-pack.json, arbor-pack.lock.json, mods/) the server takes its client set from;
# ARBOR_MODSYNC_PACK_FEED: a published latest.json URL it takes the set from instead.
if [ -n "${ARBOR_SERVER_PACK_DIR:-}" ]; then
  mkdir -p "$SERVER_DIR/config"
  cp -r "$ARBOR_SERVER_PACK_DIR" "$SERVER_DIR/pack"
  printf 'pack-file=pack/arbor-pack.json\n' >> "$SERVER_DIR/config/arbor-modsync.properties"
fi
if [ -n "${ARBOR_MODSYNC_PACK_FEED:-}" ]; then
  mkdir -p "$SERVER_DIR/config"
  printf 'pack-feed=%s\n' "$ARBOR_MODSYNC_PACK_FEED" >> "$SERVER_DIR/config/arbor-modsync.properties"
fi
if [ -n "${ARBOR_MODSYNC_HTTP_PORT:-}" ]; then
  arbor_port_free "$ARBOR_MODSYNC_HTTP_PORT" || { echo "port $ARBOR_MODSYNC_HTTP_PORT is in use; set ARBOR_MODSYNC_HTTP_PORT" >&2; exit 1; }
  mkdir -p "$SERVER_DIR/config"
  printf 'http-port=%s\nhttp-bind=127.0.0.1\n' "$ARBOR_MODSYNC_HTTP_PORT" >> "$SERVER_DIR/config/arbor-modsync.properties"
fi
[ "$HELLO" = 0 ] || printf 'greeting=Hi there\nreport-every-seconds=30\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-60\n' > "$SERVER_DIR/config/hello-arbor.properties"
# The test resource pack (scripts/test-resource-pack.py: the virtual ruby's model), served on loopback and
# pushed by the server; the client's servers.dat entry accepts it, so no prompt (ARBOR_CLIENT_PACK=0: none).
PACK_PID=""
if [ "${ARBOR_CLIENT_PACK:-1}" = 1 ]; then
  PACK_PORT="${ARBOR_PACK_PORT:-$((PORT + 1000))}"
  arbor_port_free "$PACK_PORT" || { echo "pack port $PACK_PORT is in use; set ARBOR_PACK_PORT" >&2; exit 1; }
  if [ -n "${ARBOR_PACK_ZIP:-}" ]; then   # a mod's own pack (e.g. conveyors' build/conveyors-pack.zip) instead of the test pack
    cp "$ARBOR_PACK_ZIP" "$WORK/test-pack.zip"; PACK_SHA1=$(sha1sum "$WORK/test-pack.zip" | cut -d' ' -f1)
  else
    PACK_SHA1=$(python3 -I scripts/test-resource-pack.py build "$WORK/test-pack.zip")
  fi
  python3 -I scripts/test-resource-pack.py serve "$WORK/test-pack.zip" "$PACK_PORT" > "$WORK/pack-server.log" 2>&1 &
  PACK_PID=$!
  printf 'resource-pack=http://127.0.0.1:%s/pack.zip\nresource-pack-sha1=%s\nresource-pack-id=00000000-0000-4000-8000-0000000a7b02\nrequire-resource-pack=false\n' \
    "$PACK_PORT" "$PACK_SHA1" >> "$SERVER_DIR/server.properties"
fi

# Client: the example client mod (+ extras); options read from the 26.3 Options class (javap/strings):
# skip first-run screens, small and slow on purpose (software rendering), sound off, OpenGL.
# ARBOR_CLIENT_KEEP_MODS=1: the game dir's mods/ is left exactly as it is (a second launch of the same ARBOR_CLIENT_DIR).
python3 -I scripts/write-servers-dat.py "$GAME/servers.dat" "127.0.0.1:$PORT" "${ARBOR_CLIENT_PACK:-1}"
if [ "${ARBOR_CLIENT_KEEP_MODS:-}" != 1 ]; then
  [ "$HELLO" = 0 ] || cp build/jars/hello-arbor-client.jar "$GAME/mods/"
  for j in ${ARBOR_CLIENT_MODS:-}; do cp "$j" "$GAME/mods/"; done
fi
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
  arbor_cleanup
  if [ -n "$XVFB_PID" ]; then kill "$XVFB_PID" 2>/dev/null || true; fi
  if [ -n "$PACK_PID" ]; then kill "$PACK_PID" 2>/dev/null || true; fi
  if [ "${ARBOR_KEEP:-}" != 1 ] && [ -z "${ARBOR_CLIENT_DIR:-}${ARBOR_SERVER_DIR:-}" ]; then
    [ -n "${ARBOR_SHOTS:-}" ] || { mkdir -p "$REPO/build/client-shots"; cp "$SHOTS"/*.png "$REPO/build/client-shots/" 2>/dev/null || true; }
    rm -rf "$WORK"
  fi
}
trap cleanup EXIT
trap 'exit 143' TERM INT   # so a killed run still stops its client, server and display

# Software OpenGL: without these, Xvfb's GLX loads the WSL GPU driver and crashes.
export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe
Xvfb "$DISPLAY_NUM" -screen 0 1024x640x24 -nolisten tcp > "$WORK/xvfb.log" 2>&1 &
XVFB_PID=$!
for _ in $(seq 1 20); do [ -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] && break; sleep 0.5; done
export DISPLAY="$DISPLAY_NUM"

cd "$SERVER_DIR"
if [ "${ARBOR_TITLE_ONLY:-}" != 1 ]; then
  start_server "$SERVER_DIR/console.log"
  if [ "$HELLO" = 0 ]; then wait_for 'Done (' 240; else wait_for 'server started; hello from arbor' 240; fi
fi
SERVER_LOG="$SERVER_DIR/console.log"

CP="$DL/client/client.jar:$(ls "$DL"/client/libs/*.jar | tr '\n' ':')"
UUID=$(python3 -I -c 'import hashlib,sys,uuid; h=bytearray(hashlib.md5(b"OfflinePlayer:"+sys.argv[1].encode()).digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))' ArborDev)
cd "$GAME"
# The very JVM argument README-INSTALL.md tells a user to paste into the launcher (dist/arbor-launcher-args.py,
# bare value: the shell passes it as one argument, like the launcher does). Paths with spaces are fine.
AGENT_ARG=$(python3 -I "$REPO/dist/arbor-launcher-args.py" --raw "$REPO/build/jars" --game-dir "$GAME" 2>/dev/null)
[ "$AGENT_ARG" = "-javaagent:$ARBOR_AGENT=$GAME/mods" ] || { echo "unexpected agent argument: $AGENT_ARG" >&2; exit 1; }
# ARBOR_CLIENT_VANILLA=1: the plain game, no agent (what a vanilla client does with registered content).
AGENT_ARGS=("$AGENT_ARG")
JOIN_ARGS=(--quickPlayMultiplayer "127.0.0.1:$PORT")
if [ "${ARBOR_TITLE_ONLY:-}" = 1 ]; then
  JOIN_ARGS=()
  mkdir -p "$GAME/config"
  [ "${ARBOR_THEME:-on}" != off ] || printf 'theme=false\n' > "$GAME/config/arbor.properties"
fi
[ "${ARBOR_CLIENT_VANILLA:-}" != 1 ] || AGENT_ARGS=()
"$JAVA_HOME/bin/java" -Xmx3G -XX:StackShadowPages=32 --enable-native-access=ALL-UNNAMED \
  --add-exports java.base/jdk.internal.misc=ALL-UNNAMED \
  -Dorg.lwjgl.system.SharedLibraryExtractPath="$GAME/natives" -Djna.tmpdir="$GAME/natives/jna" \
  -Dio.netty.native.workdir="$GAME/natives/netty" \
  "${AGENT_ARGS[@]}" -cp "$CP" net.minecraft.client.main.Main \
  --username ArborDev --uuid "$UUID" --accessToken 0 --version 26.3 --versionType release \
  --gameDir "$GAME" --assetsDir "$DL/assets" --assetIndex "$ASSET_INDEX" \
  --width 854 --height 480 "${JOIN_ARGS[@]}" > "$GAME/client.log" 2>&1 &
CLIENT_PID=$!
CLIENT_LOG="$GAME/client.log"

wait_client() { # pattern seconds: like wait_for, on the client log
  for _ in $(seq 1 "$2"); do
    grep -q -- "$1" "$CLIENT_LOG" && return 0
    kill -0 "$CLIENT_PID" 2>/dev/null || { echo "client exited early" >&2; tail -40 "$CLIENT_LOG" >&2; exit 1; }
    sleep 1
  done
  echo "timed out waiting for (client): $1" >&2; tail -40 "$CLIENT_LOG" >&2; exit 1
}
client_window() { xdotool search --pid "$CLIENT_PID" 2>/dev/null | tail -1; }
client_shot() { # name
  import -window root "$SHOTS/$1.png" && echo "screenshot: $SHOTS/$1.png"
}
client_key() { # xdotool key name, sent to the client window
  local w; w=$(client_window)
  [ -n "$w" ] && xdotool windowfocus --sync "$w" 2>/dev/null || true
  xdotool key --clearmodifiers "$1"
}

if [ "${ARBOR_CLIENT_VANILLA:-}" = 1 ]; then
  # No agent on the client: only the server side can be waited for. The steps script decides what to expect.
  if [ -n "${ARBOR_CLIENT_STEPS:-}" ]; then source "$ARBOR_CLIENT_STEPS"; fi
  kill "$CLIENT_PID" 2>/dev/null || true
  for _ in $(seq 1 30); do kill -0 "$CLIENT_PID" 2>/dev/null || break; sleep 1; done
  kill -9 "$CLIENT_PID" 2>/dev/null || true
  CLIENT_PID=""
  if [ "$HELLO" = 0 ]; then stop_server; else stop_server 'server stopping after'; fi
  echo "client check (vanilla client): done"
  exit 0
fi
wait_client 'game version 26.3 -> hook table client-26.3' 180
if [ "${ARBOR_TITLE_ONLY:-}" = 1 ]; then
  wait_client 'screen-hooks: TITLE built' 300
  sleep "${ARBOR_TITLE_WAIT:-10}"   # panorama fade-in, leaves in motion
  client_shot 01-title
  if [ -n "${ARBOR_CLIENT_STEPS:-}" ]; then source "$ARBOR_CLIENT_STEPS"; fi
  grep -E 'tree theme|title decor' "$CLIENT_LOG" || true
  kill "$CLIENT_PID" 2>/dev/null || true
  for _ in $(seq 1 30); do kill -0 "$CLIENT_PID" 2>/dev/null || break; sleep 1; done
  kill -9 "$CLIENT_PID" 2>/dev/null || true
  CLIENT_PID=""
  echo "client check (title only): done"
  exit 0
fi
if [ "$HELLO" = 0 ]; then
  wait_for 'ArborDev joined the game' 480
  wait_client 'network: the server runs Arbor (server mods: ' 60
  wait_for 'network: ArborDev runs Arbor (client mods: ' 30
  sleep 8 # let the vanilla offline-mode chat toast fade before the screenshot
else
  wait_client 'client started; hello from arbor' 300
  wait_for 'ArborDev joined the game' 300
  wait_for 'Hi there, ArborDev (permission level 0' 30
  wait_client 'HUD text drawn' 120
  wait_client '\[CHAT\] Hi there, ArborDev! This server runs arbor.' 60
  # Network: hello both ways, then the client mod's ping and the server mod's pong (the mod lists are in any order, so match with .*)
  wait_client 'network: the server runs Arbor (server mods: .*hello-arbor' 30
  wait_for 'network: ArborDev runs Arbor (client mods: .*hello-arbor-client' 30
  wait_for 'ping from ArborDev: ping from the client mod' 30
  wait_for 'pong sent to ArborDev: true' 10
  wait_client 'got pong for ArborDev (server tick' 30
fi
sleep 3
client_shot 01-in-world
if [ -n "${ARBOR_CLIENT_STEPS:-}" ]; then source "$ARBOR_CLIENT_STEPS"; fi

kill "$CLIENT_PID" 2>/dev/null || true
for _ in $(seq 1 30); do kill -0 "$CLIENT_PID" 2>/dev/null || break; sleep 1; done
kill -9 "$CLIENT_PID" 2>/dev/null || true
CLIENT_PID=""
wait_for 'ArborDev left the game' 30
if [ "$HELLO" = 0 ]; then stop_server; else stop_server 'server stopping after'; fi
grep -E '\[arbor' "$CLIENT_LOG" | grep -v hooked | sed -n 1,20p
echo "client check: PASS"
