#!/usr/bin/env bash
# Started by playtester (profile.json). Builds a fresh server folder under the session's data
# directory, starts the official 26.3 server with the mc-lathe agent and its OWN Swing window (no
# `nogui`), and, once the server has started, joins scripts/join_bot.py as the player.
# Loopback only (127.0.0.1), offline mode, a fresh flat world per session. Stops its own bot and
# server (by PID) when playtester stops it.
#
#   launch.sh --data-dir DIR [--playtest-out DIR]
#
# Environment: MC_SERVER_JAR (default /root/scratch/mc-lathe-dl/jar/server.jar), JAVA_HOME (a JDK 25),
# MC_LATHE_PORT (default 25591; refused if in use), MC_LATHE_EULA_FILE (the owner's accepted eula.txt),
# MC_LATHE_BOT_SECONDS (how long the bot stays, default 150). The game jar is never copied into the repo.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DATA="" OUT=""
while [ $# -gt 0 ]; do
  case "$1" in
    --data-dir) DATA="$2"; shift 2 ;;
    --playtest-out) OUT="$2"; shift 2 ;;
    *) echo "launch.sh: unknown argument $1" >&2; exit 2 ;;
  esac
done
[ -n "$DATA" ] || { echo "launch.sh: --data-dir is required" >&2; exit 2; }
JAVA_HOME="${JAVA_HOME:-/root/scratch/jdk25/jdk-25.0.5.1+2}"
JAR="${MC_SERVER_JAR:-/root/scratch/mc-lathe-dl/jar/server.jar}"
PORT="${MC_LATHE_PORT:-25591}"
EULA_FILE="${MC_LATHE_EULA_FILE:-/root/scratch/mc-lathe-server/eula.txt}"
BOT_SECONDS="${MC_LATHE_BOT_SECONDS:-150}"

[ -f "$JAR" ] || { echo "no server jar at $JAR (set MC_SERVER_JAR)" >&2; exit 1; }
if ss -ltn | awk '{print $4}' | grep -q ":$PORT\$"; then
  echo "port $PORT is in use; set MC_LATHE_PORT" >&2; exit 1
fi
grep -qs '^eula=true' "$EULA_FILE" || { echo "EULA not accepted in $EULA_FILE; owner decision (see README)" >&2; exit 2; }
for j in mc-lathe-agent hello-lathe homes playtest-probe; do
  [ -f "$ROOT/build/jars/$j.jar" ] || { echo "missing build/jars/$j.jar; run ./gradlew jars" >&2; exit 1; }
done

SERVER="$DATA/server"
rm -rf "$SERVER"
mkdir -p "$SERVER/mods" "$SERVER/config"
cp "$ROOT/build/jars/hello-lathe.jar" "$ROOT/build/jars/homes.jar" "$ROOT/build/jars/playtest-probe.jar" "$SERVER/mods/"
cp "$EULA_FILE" "$SERVER/eula.txt"
# Same config and server.properties as scripts/run-test-server.sh in bot mode.
printf 'greeting=Hi there\nreport-every-seconds=30\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-60\n' > "$SERVER/config/hello-lathe.properties"
cat > "$SERVER/server.properties" <<PROPS
server-ip=127.0.0.1
server-port=$PORT
motd=mc-lathe test server (local only)
enable-query=false
enable-rcon=false
online-mode=false
white-list=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
max-players=2
gamemode=creative
enforce-secure-profile=false
view-distance=4
simulation-distance=4
PROPS

PROBE_OPT=()
[ -z "$OUT" ] || PROBE_OPT=("-Dmclathe.playtest.out=$OUT")
SERVER_PID="" BOT_PID="" XEV_PID="" KEEPER_PID=""
cleanup() {
  trap - TERM INT EXIT
  [ -z "$BOT_PID" ] || kill "$BOT_PID" 2>/dev/null || true
  [ -z "$KEEPER_PID" ] || kill "$KEEPER_PID" 2>/dev/null || true
  [ -z "$XEV_PID" ] || kill "$XEV_PID" 2>/dev/null || true
  if [ -n "$SERVER_PID" ] && kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true   # the game's own shutdown hook saves the world and stops
    for _ in $(seq 1 30); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
    kill -9 "$SERVER_PID" 2>/dev/null || true
  fi
}
trap 'cleanup; exit 0' TERM INT
trap cleanup EXIT

cd "$SERVER"
"$JAVA_HOME/bin/java" -Xmx2G "${PROBE_OPT[@]}" -javaagent:"$ROOT/build/jars/mc-lathe-agent.jar=mods" \
  -jar "$JAR" < /dev/null > server.log 2>&1 &
SERVER_PID=$!

for _ in $(seq 1 240); do
  grep -q 'Done (' server.log 2>/dev/null && break
  kill -0 "$SERVER_PID" 2>/dev/null || { echo "server exited early" >&2; tail -30 server.log >&2; exit 1; }
  sleep 1
done
grep -q 'Done (' server.log || { echo "server did not start in 240 s" >&2; exit 1; }

# No window manager runs on the Xvfb display. playtester focuses the server window with
# `xdotool windowfocus` before every command, which hands the X input focus to Java's top-level
# window instead of the focus proxy window Java types through, so typed keys would be dropped.
# This watcher gives the focus straight back to the proxy whenever the top-level window gets it.
if [ -n "${DISPLAY:-}" ] && command -v xev >/dev/null && command -v xdotool >/dev/null; then
  TOP=$(xdotool search --name '^Minecraft server$' 2>/dev/null | head -1 || true)
  PROXY=$(xdotool search --name '^FocusProxy$' 2>/dev/null | head -1 || true)
  if [ -n "$TOP" ] && [ -n "$PROXY" ]; then
    coproc XEV { xev -id "$TOP" -event focus; }
    exec 5<&"${XEV[0]}"
    ( while read -r line <&5; do
        case "$line" in FocusIn*) xdotool windowfocus "$PROXY" ;; esac
      done ) &
    KEEPER_PID=$!
  fi
fi
# The bot waits a second before its /home, so the probe (sampling once a tick) always sees it in the Nether.
# It places its block 15 s after joining: the smoke gives it stone before that.
LATHE_BOT_PLACE_AFTER="${LATHE_BOT_PLACE_AFTER:-15}" LATHE_BOT_HOME_DELAY="${LATHE_BOT_HOME_DELAY:-1}" python3 -I "$ROOT/scripts/join_bot.py" "$PORT" LatheBot "$BOT_SECONDS" --act --place --sethome --homes > bot.log 2>&1 &
BOT_PID=$!
wait "$SERVER_PID"
