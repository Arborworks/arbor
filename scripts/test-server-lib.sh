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

# A free X display number for a private Xvfb: the first of :91, :92, ... with no socket in the X11 folder (ARBOR_X11_DIR, default
# /tmp/.X11-unix) and no /tmp/.X<n>-lock. A fixed :91 failed a whole check when another run (or a leftover Xvfb) held it.
arbor_free_display() {
  local n dir="${ARBOR_X11_DIR:-/tmp/.X11-unix}" lockdir="${ARBOR_X11_LOCK_DIR:-/tmp}"
  for n in $(seq 91 190); do
    [ -e "$dir/X$n" ] || [ -e "$lockdir/.X$n-lock" ] || { echo ":$n"; return 0; }
  done
  return 1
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
# The mod's "40 ticks after join" line names how many players are online WHEN THE TASK RUNS, 40 ticks (2 s on a healthy
# server) after the join. A busy machine slows the ticks, and the next bot of the test joins first: "(online: 2)" is as
# right as "(online: 1)". The line is proof that the delayed task ran for that player, so the count is not pinned.
ARBOR_AFTER_JOIN_RE='40 ticks after join: sent message, action bar and title to ArborBot (online: [12])'

# What a failed wait should say about the host: the game kicks a player whose keepalive answer is over 15 s late, and a
# tick loop stalled by an overloaded machine cannot read the answer (a clean player "Timed out" while the server "can't keep
# up"). That looks like a product failure and is not one. Prints the evidence from the server log $1 (and keeps a copy of the
# log in $ARBOR_KEEP_LOG_DIR if set, because the test folder is deleted); prints nothing for a healthy log.
arbor_failure_report() { # log
  local log=$1 stalls kicks
  [ -f "$log" ] || return 0
  if [ -n "${ARBOR_KEEP_LOG_DIR:-}" ] && mkdir -p "$ARBOR_KEEP_LOG_DIR"; then
    cp "$log" "$ARBOR_KEEP_LOG_DIR/$(basename "$PWD")-$(basename "$log")" 2>/dev/null || true
  fi
  stalls=$(sed -n "s/.*Can't keep up! Is the server overloaded? Running \([0-9]*\)ms.*/\1/p" "$log" | sort -n | tail -1)
  kicks=$(grep -c "lost connection: Timed out" "$log" || true)
  if [ "${kicks:-0}" -gt 0 ] || [ "${stalls:-0}" -ge 10000 ]; then
    echo "HOST OVERLOAD? the server's tick loop stalled up to ${stalls:-0} ms and kicked ${kicks:-0} player(s) with 'Timed out' (log: $log)." >&2
    echo "This is the machine, not Arbor: rerun when the load is lower (uptime: $(cut -d' ' -f1-3 /proc/loadavg 2>/dev/null))." >&2
  fi
}

wait_for() { # pattern seconds
  for _ in $(seq 1 $(( $2 * ${ARBOR_WAIT_SCALE:-3} ))); do
    grep -q -- "$1" "$LOG" && return 0
    kill -0 "$PID" 2>/dev/null || { echo "server exited early" >&2; tail -40 "$LOG"; arbor_failure_report "$LOG"; exit 1; }
    sleep 1
  done
  echo "timed out waiting for: $1" >&2; tail -30 "$LOG" >&2; arbor_failure_report "$LOG"; exit 1
}

expect() { # regex file what
  grep -qE -- "$1" "$2" || { echo "missing: $3" >&2; exit 1; }
}
