#!/usr/bin/env bash
# Shared helpers for scripts that run a local, loopback-only 26.3 test server with the arbor
# agent: scripts/run-test-server.sh here, and the checks of mods kept in their own repos (they
# source this file from an arbor checkout). Source it; it defines functions only.
#
#   source <arbor>/scripts/test-server-lib.sh
#   arbor_prepare_dir DIR PORT BOT   # mods/ + config/ folders, server.properties, EULA check
#   cd DIR; start_server console.log # needs JAVA_HOME, MC_SERVER_JAR, ARBOR_AGENT (the agent jar)
#   wait_for 'pattern' SECONDS; echo 'console command' >&3; expect 'regex' FILE 'what'; stop_server
#
# BOT=1 means offline mode, creative mode and enforce-secure-profile=false, so scripts/join_bot.py can
# join (the server is bound to 127.0.0.1 only). The game jar is never copied, modified or redistributed.

arbor_port_free() { # port
  ! ss -ltn | awk '{print $4}' | grep -q ":$1\$"
}

arbor_prepare_dir() { # dir port bot(0|1)
  local dir=$1 port=$2 bot=$3
  mkdir -p "$dir/mods" "$dir/config"
  if [ "${ARBOR_ACCEPT_EULA:-}" = true ]; then echo "eula=true" > "$dir/eula.txt"; fi
  if ! grep -qs '^eula=true' "$dir/eula.txt"; then
    echo "EULA not accepted in $dir/eula.txt; owner decision (see the arbor README)" >&2; return 2
  fi
  cat > "$dir/server.properties" <<EOF
server-ip=127.0.0.1
server-port=$port
motd=arbor test server (local only)
enable-query=false
enable-rcon=false
online-mode=$([ "$bot" = 1 ] && echo false || echo true)
white-list=$([ "$bot" = 1 ] && echo false || echo true)
level-type=${ARBOR_LEVEL_TYPE:-minecraft\:flat}
${ARBOR_LEVEL_SEED:+level-seed=$ARBOR_LEVEL_SEED}
generate-structures=${ARBOR_STRUCTURES:-false}
spawn-protection=0
max-players=2
gamemode=$([ "$bot" = 1 ] && echo creative || echo survival)
enforce-secure-profile=$([ "$bot" = 1 ] && echo false || echo true)
view-distance=4
simulation-distance=4
# test servers on a busy machine: no watchdog kill when one tick stalls (the waits time out instead)
max-tick-time=-1
EOF
}

PID=""
LOG=""
start_server() { # log file; run in the server folder. Console commands go to fd 3.
  LOG=$1
  rm -f console.in && mkfifo console.in
  "$JAVA_HOME/bin/java" -Xmx2G -javaagent:"$ARBOR_AGENT=mods" -jar "$MC_SERVER_JAR" nogui < console.in > "$LOG" 2>&1 &
  PID=$!
  exec 3> console.in   # keeps the server's stdin open
}

start_server_vanilla() { # log file; like start_server but WITHOUT the agent: the plain game, to prove a world stays valid
  LOG=$1
  rm -f console.in && mkfifo console.in
  "$JAVA_HOME/bin/java" -Xmx2G -jar "$MC_SERVER_JAR" nogui < console.in > "$LOG" 2>&1 &
  PID=$!
  exec 3> console.in
}

stop_server() { # [pattern]: graceful, the server's own console command, then only our own PID if needed.
  # With a pattern, that line must appear (e.g. a mod's server_stopping proof line) or the script exits.
  echo stop >&3
  wait_for "${1:-Stopping server}" 60
  for _ in $(seq 1 180); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
  kill "$PID" 2>/dev/null || true
  wait "$PID" 2>/dev/null || true
  exec 3>&-; rm -f console.in
  PID=""
}

arbor_cleanup() { # for an EXIT trap
  if [ -n "$PID" ]; then kill "$PID" 2>/dev/null || true; fi
  rm -f console.in
}

# Waits return as soon as the line appears, so a longer limit only matters when a step really fails.
# ARBOR_WAIT_SCALE (default 3) stretches every limit for busy machines, where bot steps run slowly.
# A bot's stay is wall-clock time too: scale it the same way, or on a busy machine the steps before a
# bot's last cue outlast its stay and it leaves first.
bot_stay() { # seconds
  echo $(( $1 * ${ARBOR_WAIT_SCALE:-3} ))
}
wait_for() { # pattern seconds
  for _ in $(seq 1 $(( $2 * ${ARBOR_WAIT_SCALE:-3} ))); do
    grep -q -- "$1" "$LOG" && return 0
    kill -0 "$PID" 2>/dev/null || { echo "server exited early" >&2; tail -40 "$LOG"; exit 1; }
    sleep 1
  done
  echo "timed out waiting for: $1" >&2; tail -30 "$LOG" >&2; exit 1
}

expect() { # regex file what
  grep -qE -- "$1" "$2" || { echo "missing: $3" >&2; exit 1; }
}
