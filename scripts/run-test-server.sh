#!/usr/bin/env bash
# Runs a local, loopback-only 26.3 test server with the mc-lathe agent and the example mod,
# waits for the proof lines, then stops the server it started (by PID) and prints them.
#
#   JAVA_HOME=<jdk 25>  MC_SERVER_JAR=<official server.jar>  scripts/run-test-server.sh
#
# Optional: MC_LATHE_SERVER_DIR (default /root/scratch/mc-lathe-server), MC_LATHE_PORT (25591),
# MC_LATHE_ACCEPT_EULA=true writes eula=true (only if the owner has accepted the Minecraft EULA).
# MC_LATHE_JOIN_BOT=1 joins scripts/join_bot.py to test player_joined; this needs offline mode,
# so it sets online-mode=false (the server is bound to 127.0.0.1 only), creative mode (so one
# START_DESTROY_BLOCK breaks a block) and enforce-secure-profile=false (the bot's chat is unsigned).
# The bot then chats, runs /lathe and /hello, uses, breaks and places blocks, runs /sethome and,
# after the console moves it to the Nether, /home. Then the server is stopped (the bot is offline
# by then) and started again on the same world: the bot is moved away, /home must still work from
# the saved data, and once the home is blocked /home must refuse. The console runs `lathe`.
# The game jar is never copied into this repo, never modified on disk, never redistributed.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${MC_LATHE_SERVER_DIR:-/root/scratch/mc-lathe-server}"
PORT="${MC_LATHE_PORT:-25591}"

if ss -ltn | awk '{print $4}' | grep -q ":$PORT\$"; then
  echo "port $PORT is in use; set MC_LATHE_PORT" >&2; exit 1
fi
[ -f build/jars/mc-lathe-agent.jar ] || ./gradlew -q jars

mkdir -p "$DIR/mods" "$DIR/config"
cp build/jars/hello-lathe.jar build/jars/homes.jar "$DIR/mods/"
# Proves the per-mod config file is read: the join greeting comes from here.
# protect-at-or-below-y=-62: the flat world's dirt; the bot may break the grass at -61, not the dirt under it.
# deny-place-at-or-above-y=-60: placing on top of the grass is refused, placing lower is allowed.
printf 'greeting=Hi there\nreport-every-seconds=30\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-60\n' > "$DIR/config/hello-lathe.properties"
if [ "${MC_LATHE_ACCEPT_EULA:-}" = true ]; then echo "eula=true" > "$DIR/eula.txt"; fi
if ! grep -qs '^eula=true' "$DIR/eula.txt"; then
  echo "EULA not accepted in $DIR/eula.txt; owner decision (see README)" >&2; exit 2
fi
cat > "$DIR/server.properties" <<EOF
server-ip=127.0.0.1
server-port=$PORT
motd=mc-lathe test server (local only)
enable-query=false
enable-rcon=false
online-mode=$([ "${MC_LATHE_JOIN_BOT:-}" = 1 ] && echo false || echo true)
white-list=$([ "${MC_LATHE_JOIN_BOT:-}" = 1 ] && echo false || echo true)
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
max-players=2
gamemode=$([ "${MC_LATHE_JOIN_BOT:-}" = 1 ] && echo creative || echo survival)
enforce-secure-profile=$([ "${MC_LATHE_JOIN_BOT:-}" = 1 ] && echo false || echo true)
view-distance=4
simulation-distance=4
EOF

AGENT="$PWD/build/jars/mc-lathe-agent.jar"
BOT="$PWD/scripts/join_bot.py"
cd "$DIR"
PID=""
start_server() { # log file
  LOG=$1
  rm -f console.in && mkfifo console.in
  "$JAVA_HOME/bin/java" -Xmx2G -javaagent:"$AGENT=mods" -jar "$MC_SERVER_JAR" nogui < console.in > "$LOG" 2>&1 &
  PID=$!
  exec 3> console.in   # keep the server's stdin open; console commands go to fd 3
}
stop_server() { # graceful: the server's own console command, then only our own PID if needed
  echo stop >&3
  wait_for 'server stopping after' 60
  for _ in $(seq 1 60); do kill -0 "$PID" 2>/dev/null || break; sleep 1; done
  kill "$PID" 2>/dev/null || true
  wait "$PID" 2>/dev/null || true
  exec 3>&-; rm -f console.in
  PID=""
}
trap '[ -n "$PID" ] && kill "$PID" 2>/dev/null; rm -f console.in' EXIT

wait_for() { # pattern seconds
  for _ in $(seq 1 "$2"); do
    grep -q -- "$1" "$LOG" && return 0
    kill -0 "$PID" 2>/dev/null || { echo "server exited early" >&2; tail -40 "$LOG"; exit 1; }
    sleep 1
  done
  echo "timed out waiting for: $1" >&2; tail -30 "$LOG" >&2; exit 1
}
expect() { # pattern file what
  grep -qE -- "$1" "$2" || { echo "missing: $3" >&2; exit 1; }
}

rm -rf mc-lathe-data/hello-lathe/server.properties   # the start counter begins at 1 for this world
start_server console.log
wait_for 'game version 26.3 -> hook table server-26.3' 60
wait_for 'server started; hello from mc-lathe' 240
wait_for 'server start #1 (from mod data)' 10
echo lathe >&3           # built-in command from the server console
wait_for 'mc-lathe: 2 mod(s) loaded: hello-lathe, homes' 30
wait_for 'repeating task ran 3 times, cancelled' 30
if [ "${MC_LATHE_JOIN_BOT:-}" = 1 ]; then
  # In the background, so the console can target the bot while it is online; failures show up in the waits.
  python3 -I "$BOT" "$PORT" LatheBot 30 --act --place --sethome --homes > bot.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, LatheBot (permission level 0, at minecraft:overworld' 30
  echo "give LatheBot minecraft:stone 4" >&3      # something to place
  wait_for 'LatheBot has no home' 30
  wait_for 'home of LatheBot set at minecraft:overworld' 30
  wait_for 'chat from LatheBot: hello from the test bot' 30
  wait_for '/hello run by LatheBot' 30
  wait_for 'LatheBot used block at' 30
  wait_for 'LatheBot broke block at' 30
  wait_for '/hello run by LatheBot for Alex' 30
  wait_for 'kept block at .*-62.* LatheBot may not break it' 30
  wait_for 'dropped chat from LatheBot' 30
  wait_for '40 ticks after join: sent message, action bar and title to LatheBot (online: 1)' 30
  echo "poke LatheBot 3" >&3   # operator-only command from the console (permission level 4)
  wait_for '/poke run by Server: poked LatheBot 3 time(s) (sender is not a player, level 4: true)' 30
  wait_for 'LatheBot places a block at -\?[0-9]*, -61, ' 30
  wait_for 'kept LatheBot from placing a block at -\?[0-9]*, -60, .*(y >= -60)' 30
  # A home in another dimension: move the bot to the Nether; the bot then runs /home.
  echo "execute in minecraft:the_nether run tp LatheBot 8 100 8" >&3
  wait_for 'teleported LatheBot home from minecraft:the_nether .* to minecraft:overworld .*; now at minecraft:overworld' 30
  wait_for 'LatheBot left' 40      # the bot leaves on its own: offline when the server stops
  wait "$BOT_PID" || true
  cat bot.log
  expect 'got reply: .*mc-lathe: 2 mod\(s\) loaded' bot.log "the /lathe reply"
  expect 'got reply: .*Hi there, Alex' bot.log "the /hello Alex reply"
  expect 'got reply: .*You have no home yet' bot.log "the no-home reply"
  expect 'got reply: .*This server runs mc-lathe' bot.log "the scheduled chat message"
  expect 'got reply: .*mc-lathe action bar for LatheBot' bot.log "the action bar"
  expect 'got title: .*mc-lathe' bot.log "the title"
  expect 'got subtitle: .*hello LatheBot' bot.log "the subtitle"
  expect 'respawn packet' bot.log "the dimension change"
  expect 'back home at' bot.log "the bot coming home"
  ! grep -q 'permission check unavailable' "$LOG" || { echo "permission check failed on the real server" >&2; exit 1; }
  ! grep -q '/poke run by LatheBot' "$LOG" || { echo "non-operator could run /poke" >&2; exit 1; }
  ! grep -q 'forbidden' <(grep '<LatheBot>' "$LOG") || { echo "cancelled chat was broadcast" >&2; exit 1; }
  expect 'block update at -?[0-9]+, -62, -?[0-9]+ -> state [1-9]' bot.log "a block resync for the kept block"
  expect 'block update at -?[0-9]+, -60, -?[0-9]+ -> state 0$' bot.log "an air resync for the refused placement"
fi
wait_for 'tick 600' 120
stop_server
grep -E 'mc-lathe' console.log

if [ "${MC_LATHE_JOIN_BOT:-}" = 1 ]; then
  # Restart on the same world: mod data must still be there.
  start_server console2.log
  wait_for 'server started; hello from mc-lathe' 240
  wait_for 'server start #2 (from mod data)' 10
  python3 -I "$BOT" "$PORT" LatheBot 20 --homes > bot2.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, LatheBot' 30
  sleep 2
  echo "tp LatheBot ~20 ~ ~" >&3          # away from home; the bot then runs /home
  wait_for 'teleported LatheBot home from minecraft:overworld' 30
  # Block the home where the bot now stands; /home must refuse and change nothing.
  echo "execute at LatheBot run setblock ~ ~ ~ minecraft:stone" >&3
  wait_for 'home of LatheBot is not safe (minecraft:stone where your feet go' 30
  wait "$BOT_PID" || true
  cat bot2.log
  expect 'got reply: .*is not safe right now' bot2.log "the unsafe-home reply"
  stop_server
  grep -E 'mc-lathe' console2.log | grep -v hooked
fi
trap - EXIT
