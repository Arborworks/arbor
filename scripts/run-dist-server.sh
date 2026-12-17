#!/usr/bin/env bash
# Proves the distribution zip on the real server: builds it (./gradlew dist), unzips it into a fresh
# temp folder WITH SPACES in its name, starts the official server jar with the zip's own
# start-server.sh (the agent and the mods folder come from that script), lets the join bot in, checks
# "arbor: N mod(s) loaded", the hello-arbor greeting and the tutorial mod (examples/getting-started: loads, writes its config, answers /greet), and stops the server by PID.
#
#   JAVA_HOME=<jdk 25>  MC_SERVER_JAR=<official server.jar>  scripts/run-dist-server.sh
#
# Optional: ARBOR_PORT (25591). The EULA is taken from ARBOR_EULA_FILE (default
# /root/scratch/arbor-server/eula.txt, a file you accepted) or ARBOR_ACCEPT_EULA=true; the
# shipped script itself never accepts it. The game jar is used in place (MC_SERVER_JAR), never copied.
set -euo pipefail
cd "$(dirname "$0")/.."
REPO="$PWD"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }

./gradlew --console=plain -q dist :examples:getting-started:jar
ZIP=$(ls build/dist/arbor-*.zip)
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor dist.XXXXXX")"   # a space on purpose
trap 'arbor_cleanup; rm -rf "$WORK"' EXIT
unzip -q "$ZIP" -d "$WORK"
DIR=$(echo "$WORK"/arbor-*)
for f in arbor-agent.jar arbor-bridge.jar start-server.sh start-server.bat arbor-launcher-args.py \
         arbor-launcher-args.ps1 arbor-app.ps1 arbor.ico arbor.png \
         arbor_splash_banner.png arbor_splash_bg.png ART-LICENSE.txt VERSION.txt README-INSTALL.md LICENSE examples/hello-arbor.jar examples/hello-arbor-client.jar; do
  [ -f "$DIR/$f" ] || { echo "the zip lacks $f" >&2; exit 1; }
done
[ -x "$DIR/start-server.sh" ] || { echo "start-server.sh is not executable in the zip" >&2; exit 1; }
! unzip -Z1 "$ZIP" | grep -qiE '(^|/)(server|client)\.jar$|\.class$|libraries/' || { echo "the zip holds game files" >&2; exit 1; }

# The server folder is the unzipped folder itself (what the README tells a user to do).
arbor_prepare_dir "$DIR" "$PORT" 1 || {
  [ -f "${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}" ] && grep -q '^eula=true' "${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}" \
    && cp "${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}" "$DIR/eula.txt" && arbor_prepare_dir "$DIR" "$PORT" 1; }
cp "$DIR/examples/hello-arbor.jar" "$DIR/mods/"
cp "$REPO/examples/getting-started/build/libs/greeter.jar" "$DIR/mods/"   # the tutorial mod of docs/getting-started.md

# Too-old Java: a stand-in "java" reporting 21 makes the script stop with a clear message (nothing is started).
mkdir -p "$WORK/fake-jdk/bin"
printf '#!/bin/sh\necho '\''openjdk version "21.0.4" 2024-07-16'\'' >&2\n' > "$WORK/fake-jdk/bin/java"
chmod +x "$WORK/fake-jdk/bin/java"
if OLD=$(JAVA_HOME="$WORK/fake-jdk" MC_SERVER_JAR="$MC_SERVER_JAR" "$DIR/start-server.sh" 2>&1); then
  echo "start-server.sh accepted Java 21" >&2; exit 1
fi
case "$OLD" in *"Java 21"*"need Java 25"*) ;; *) echo "unclear old-Java message: $OLD" >&2; exit 1;; esac

cd "$DIR"
LOG=console.log
rm -f console.in && mkfifo console.in
# The user's way to start: the script (it execs java, so $! is the server's own PID).
MC_SERVER_JAR="$MC_SERVER_JAR" ARBOR_MEMORY=2G ./start-server.sh < console.in > "$LOG" 2>&1 &
PID=$!
exec 3> console.in
wait_for 'game version 26.3 -> hook table server-26.3' 60
wait_for 'server started; hello from arbor' 240
echo arbor >&3
wait_for 'arbor: 2 mod(s) loaded: greeter, hello-arbor' 30
echo 'greet Tester' >&3
wait_for 'Welcome, Tester!' 30
python3 -I "$OLDPWD/scripts/join_bot.py" "$PORT" ArborBot 8 > bot.log 2>&1 &
BOT_PID=$!
wait_for 'welcome, ArborBot (permission level 0, at minecraft:overworld' 60
wait "$BOT_PID" || true
expect 'greeter.*loaded on the SERVER .greeting .Welcome'  console.log "the tutorial mod loaded on the server"
[ -f config/greeter.properties ] && grep -q '^greeting=Welcome' config/greeter.properties || { echo "the tutorial mod wrote no config/greeter.properties" >&2; exit 1; }
# The agent's mods folder is the one the script passed: the config and data folders sit next to it.
[ -d config ] && [ -d mods ] || { echo "config/ or mods/ missing next to the script" >&2; exit 1; }
# The launcher-argument tool, on this very folder (which has a space in its path).
ARGS=$(python3 -I arbor-launcher-args.py --raw "$PWD" 2>/dev/null)
case "$ARGS" in "-javaagent:$PWD/arbor-agent.jar="*) ;; *) echo "unexpected launcher argument: $ARGS" >&2; exit 1;; esac
stop_server 'Stopping server'
grep -q 'Stopping server' "$LOG"
! grep -q 'Exception' "$LOG" || { echo "an exception in the distribution server log" >&2; grep -n Exception "$LOG" | head >&2; exit 1; }
echo "dist: zip unzipped into a path with a space, start-server.sh ran the real server with the agent, 'arbor: 2 mod(s) loaded: greeter, hello-arbor', the tutorial mod's /greet and config file, greeting seen by the join bot, stopped by PID"
