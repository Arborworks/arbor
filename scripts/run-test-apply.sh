#!/usr/bin/env bash
# Real-client proof of "apply a staged mod set at launch" (docs/mod-set-sync.md, section 4): the REAL 26.3 client with
# the Arbor agent on a private virtual display, no server. A mod set is staged by hand (the stage and plan a one-click fix
# writes; the fingerprint is computed by this script in Python, so the spec's algorithm is checked across languages), then
# the client is launched:
#
#   scripts/run-test-apply.sh confirm    launch 1 applies the set and reaches the title screen (confirmed), launch 2 changes nothing
#   scripts/run-test-apply.sh abandon    launch 1 applies the set but is stopped before the game starts, launch 2 rolls it back
#
# Options: ARBOR_DISPLAY (default :93), ARBOR_SHOTS (screenshot folder, default build/apply-shots), ARBOR_DL like run-test-client.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO="$PWD"
SCENARIO="${1:?usage: run-test-apply.sh confirm|abandon}"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
DL="${ARBOR_DL:-/root/scratch/arbor-dl}"
DISPLAY_NUM="${ARBOR_DISPLAY:-:93}"
SHOTS="${ARBOR_SHOTS:-$REPO/build/apply-shots}"
[ ! -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] || { echo "display $DISPLAY_NUM is in use; set ARBOR_DISPLAY" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars
[ -f build/client-test-mods/config-demo.jar ] && [ -f build/test-mods/svc-provider.jar ] || ./gradlew -q testMods clientTestMods
ASSET_INDEX=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["assetIndex"]["id"])' "$DL/26.3.json")
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-apply.XXXXXX")"
GAME="$WORK/game"
mkdir -p "$GAME/mods" "$SHOTS"
cp build/jars/hello-arbor-client.jar build/test-mods/svc-provider.jar "$GAME/mods/"
cat > "$GAME/options.txt" <<'EOF'
onboardAccessibility:false
skipMultiplayerWarning:true
joinedFirstServer:true
tutorialStep:none
narrator:0
maxFps:30
enableVsync:false
pauseOnLostFocus:false
fullscreen:false
realmsNotifications:false
soundCategory_master:0.0
preferredGraphicsBackend:"opengl"
EOF

# The stage a one-click fix writes: add config-demo, move svc-provider aside (match exactly). Target set: hello-arbor-client + config-demo.
FP=$(python3 -I - "$GAME" "$REPO/build/client-test-mods/config-demo.jar" "$REPO/build/jars/hello-arbor-client.jar" <<'PY'
import hashlib, json, os, shutil, sys, zipfile
game, demo, hello = sys.argv[1:4]
def entry(path):
    props = dict(l.split("=", 1) for l in zipfile.ZipFile(path).read("arbor-mod.properties").decode().splitlines() if "=" in l)
    return props["id"], props.get("version", "unknown"), hashlib.sha256(open(path, "rb").read()).hexdigest()
target = sorted([entry(demo), entry(hello)])
text = "arbor-fp1" + "".join("\n%s %s %s" % e for e in target)
fp = hashlib.sha256(text.encode()).hexdigest()[:12]
stage = os.path.join(game, "mods-staged", fp)
os.makedirs(stage)
did, dver, dsha = entry(demo)
name = "%s-%s.jar" % (did, dver)
shutil.copy(demo, os.path.join(stage, name))
plan = {"format": "arbor-plan/1", "pack": "", "version": "", "fingerprint": fp, "match_exactly": True,
        "add": [{"id": did, "version": dver, "sha256": dsha, "file": name}], "move_aside": ["svc-provider.jar"]}
json.dump(plan, open(os.path.join(stage, "plan.json"), "w"), indent=1)
json.dump({"format": "arbor-pending/1", "fingerprint": fp}, open(os.path.join(game, "mods-staged", "pending.json"), "w"))
print(fp)
PY
)
echo "staged mod set $FP; mods/ now: $(ls "$GAME/mods" | tr '\n' ' ')"

export LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe
CLIENT_PID="" XVFB_PID=""
cleanup() {
  [ -z "$CLIENT_PID" ] || kill "$CLIENT_PID" 2>/dev/null || true
  [ -z "$XVFB_PID" ] || kill "$XVFB_PID" 2>/dev/null || true
  [ "${ARBOR_KEEP:-}" = 1 ] || rm -rf "$WORK"
}
trap cleanup EXIT
trap 'exit 143' TERM INT
Xvfb "$DISPLAY_NUM" -screen 0 1024x640x24 -nolisten tcp > "$WORK/xvfb.log" 2>&1 &
XVFB_PID=$!
for _ in $(seq 1 20); do [ -e "/tmp/.X11-unix/X${DISPLAY_NUM#:}" ] && break; sleep 0.5; done
export DISPLAY="$DISPLAY_NUM"

CP="$DL/client/client.jar:$(ls "$DL"/client/libs/*.jar | tr '\n' ':')"
UUID=$(python3 -I -c 'import hashlib,sys,uuid; h=bytearray(hashlib.md5(b"OfflinePlayer:"+sys.argv[1].encode()).digest()); h[6]=h[6]&0x0f|0x30; h[8]=h[8]&0x3f|0x80; print(uuid.UUID(bytes=bytes(h)))' ArborDev)
AGENT_ARG=$(python3 -I "$REPO/dist/arbor-launcher-args.py" --raw "$REPO/build/jars" --game-dir "$GAME")

launch() { # n: starts the client, log in $WORK/client-n.log
  LOG="$WORK/client-$1.log"
  (cd "$GAME" && exec "$JAVA_HOME/bin/java" -Xmx3G -XX:StackShadowPages=32 --enable-native-access=ALL-UNNAMED \
    --add-exports java.base/jdk.internal.misc=ALL-UNNAMED \
    -Dorg.lwjgl.system.SharedLibraryExtractPath="$GAME/natives" -Djna.tmpdir="$GAME/natives/jna" -Dio.netty.native.workdir="$GAME/natives/netty" \
    "$AGENT_ARG" -cp "$CP" net.minecraft.client.main.Main --username ArborDev --uuid "$UUID" --accessToken 0 --version 26.3 \
    --versionType release --gameDir "$GAME" --assetsDir "$DL/assets" --assetIndex "$ASSET_INDEX" --width 854 --height 480 > "$LOG" 2>&1) &
  CLIENT_PID=$!
}
wait_log() { # pattern seconds
  for _ in $(seq 1 "$2"); do
    grep -q -- "$1" "$LOG" && return 0
    kill -0 "$CLIENT_PID" 2>/dev/null || { echo "client exited early" >&2; tail -30 "$LOG" >&2; exit 1; }
    sleep 1
  done
  echo "timed out waiting for: $1" >&2; tail -30 "$LOG" >&2; exit 1
}
stop() {
  kill "$CLIENT_PID" 2>/dev/null || true
  for _ in $(seq 1 30); do kill -0 "$CLIENT_PID" 2>/dev/null || break; sleep 1; done
  kill -9 "$CLIENT_PID" 2>/dev/null || true
  CLIENT_PID=""
}
show() { grep -E 'modsync:' "$LOG" | sed "s/^/launch $1: /"; echo "launch $1: mods/ = $(ls "$GAME/mods" | tr '\n' ' ')"; }

if [ "$SCENARIO" = confirm ]; then
  launch 1
  wait_log 'modsync: applied: applied the staged mod set '"$FP" 240
  wait_log 'client started\|hook table client-26.3' 240
  wait_log 'modsync: the new mod set started fine (confirmed)' 240
  sleep 8; import -window root "$SHOTS/apply-title-screen.png" && echo "screenshot: $SHOTS/apply-title-screen.png"
  show 1
  [ "$(ls "$GAME/mods" | tr '\n' ' ')" = "config-demo-0.3.0.jar hello-arbor-client.jar " ] || { echo "unexpected mods/ after apply" >&2; exit 1; }
  stop
  launch 2
  wait_log 'modsync: this client' 240
  wait_log 'hook table client-26.3' 240
  sleep 2
  grep -q 'modsync: applied\|rolled-back' "$LOG" && { echo "launch 2 changed something" >&2; exit 1; }
  show 2
  grep -q '"status": "confirmed"' "$GAME/mods-staged/applied.json" || { echo "status is not confirmed" >&2; cat "$GAME/mods-staged/applied.json" >&2; exit 1; }
  stop
elif [ "$SCENARIO" = abandon ]; then
  launch 1
  wait_log 'modsync: applied: applied the staged mod set '"$FP" 240
  stop # before the game started: the new set never proved itself
  show 1
  grep -q '"status": "probation"' "$GAME/mods-staged/applied.json" || { echo "status is not probation" >&2; exit 1; }
  launch 2
  wait_log 'modsync: rolled-back: the mod set applied at ' 240
  wait_log 'hook table client-26.3' 240
  show 2
  [ "$(ls "$GAME/mods" | tr '\n' ' ')" = "hello-arbor-client.jar svc-provider.jar " ] || { echo "mods/ was not restored" >&2; ls "$GAME/mods" >&2; exit 1; }
  ls "$GAME"/mods-disabled/*-failed/ | sed 's/^/mods-disabled failed set: /'
  grep -q '"status": "rolled-back"' "$GAME/mods-staged/applied.json" || { echo "status is not rolled-back" >&2; exit 1; }
  stop
else
  echo "scenario must be confirm or abandon" >&2; exit 1
fi
echo "apply check ($SCENARIO): PASS"
