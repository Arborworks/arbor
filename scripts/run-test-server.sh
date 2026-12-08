#!/usr/bin/env bash
# Runs a local, loopback-only 26.3 test server with the arbor agent and the example mod,
# waits for the proof lines, then stops the server it started (by PID) and prints them.
#
#   JAVA_HOME=<jdk 25>  MC_SERVER_JAR=<official server.jar>  scripts/run-test-server.sh
#
# Optional: ARBOR_SERVER_DIR (default /root/scratch/arbor-server), ARBOR_PORT (25591),
# ARBOR_ACCEPT_EULA=true writes eula=true (only if the owner has accepted the Minecraft EULA).
# ARBOR_JOIN_BOT=1 joins scripts/join_bot.py to test player_joined; this needs offline mode,
# so it sets online-mode=false (the server is bound to 127.0.0.1 only), creative mode (so one
# START_DESTROY_BLOCK breaks a block) and enforce-secure-profile=false (the bot's chat is unsigned).
# The bot then chats, runs /arbor and /hello, uses, breaks and places blocks, runs /mark and,
# after the console moves it to the Nether, /back. Then the server is stopped (the bot is offline
# by then) and started again on the same world: the bot is moved away, /back must still work from
# the saved data, and once the marked spot is blocked /back must refuse. The console runs `arbor`.
# Helpers (server folder, start/stop by PID, waits) are in scripts/test-server-lib.sh.
# The game jar is never copied into this repo, never modified on disk, never redistributed.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:-/root/scratch/arbor-server}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh

arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars

BOT_MODE=$([ "${ARBOR_JOIN_BOT:-}" = 1 ] && echo 1 || echo 0)
arbor_prepare_dir "$DIR" "$PORT" "$BOT_MODE"
rm -f "$DIR"/mods/*.jar   # this script owns the folder: only the mods below
cp build/jars/hello-arbor.jar "$DIR/mods/"
# Proves the per-mod config file is read: the join greeting comes from here.
# protect-at-or-below-y=-62: the flat world's dirt; the bot may break the grass at -61, not the dirt under it.
# deny-place-at-or-above-y=-60: placing on top of the grass is refused, placing lower is allowed.
printf 'greeting=Hi there\nreport-every-seconds=30\nprotect-at-or-below-y=-62\ndeny-place-at-or-above-y=-60\n' > "$DIR/config/hello-arbor.properties"

export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
BOT="$PWD/scripts/join_bot.py"
cd "$DIR"
trap arbor_cleanup EXIT

rm -rf arbor-data/hello-arbor/server.properties   # the start counter begins at 1 for this world
start_server console.log
wait_for 'game version 26.3 -> hook table server-26.3' 60
wait_for 'server started; hello from arbor' 240
wait_for 'server start #1 (from mod data)' 10
echo arbor >&3           # built-in command from the server console
wait_for 'arbor: 1 mod(s) loaded: hello-arbor' 30
wait_for 'repeating task ran 3 times, cancelled' 30
if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # In the background, so the console can target the bot while it is online; failures show up in the waits.
  python3 -I "$BOT" "$PORT" ArborBot 30 --act --place --mark --back > bot.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, ArborBot (permission level 0, at minecraft:overworld' 30
  echo "give ArborBot minecraft:stone 4" >&3      # something to place
  wait_for 'ArborBot has no mark' 30
  wait_for 'mark of ArborBot set at minecraft:overworld' 30
  wait_for 'chat from ArborBot: hello from the test bot' 30
  wait_for '/hello run by ArborBot' 30
  wait_for 'ArborBot used block at' 30
  wait_for 'ArborBot broke block at' 30
  wait_for '/hello run by ArborBot for Alex' 30
  wait_for 'kept block at .*-62.* ArborBot may not break it' 30
  wait_for 'dropped chat from ArborBot' 30
  wait_for '40 ticks after join: sent message, action bar and title to ArborBot (online: 1)' 30
  echo "poke ArborBot 3" >&3   # operator-only command from the console (permission level 4)
  wait_for '/poke run by Server: poked ArborBot 3 time(s) (sender is not a player, level 4: true)' 30
  wait_for 'ArborBot places a block at -\?[0-9]*, -61, ' 30
  wait_for 'kept ArborBot from placing a block at -\?[0-9]*, -60, .*(y >= -60)' 30
  # Back from another dimension: move the bot to the Nether; the bot then runs /back.
  echo "execute in minecraft:the_nether run tp ArborBot 8 100 8" >&3
  wait_for 'took ArborBot back from minecraft:the_nether .* to minecraft:overworld .*; now at minecraft:overworld' 30
  wait_for 'ArborBot left' 40      # the bot leaves on its own: offline when the server stops
  wait "$BOT_PID" || true
  cat bot.log
  expect 'got reply: .*arbor: 1 mod\(s\) loaded' bot.log "the /arbor reply"
  expect 'got reply: .*Hi there, Alex' bot.log "the /hello Alex reply"
  expect 'got reply: .*Nothing marked yet' bot.log "the no-mark reply"
  expect 'got reply: .*This server runs arbor' bot.log "the scheduled chat message"
  expect 'got reply: .*arbor action bar for ArborBot' bot.log "the action bar"
  expect 'got title: .*arbor' bot.log "the title"
  expect 'got subtitle: .*hello ArborBot' bot.log "the subtitle"
  expect 'respawn packet' bot.log "the dimension change"
  expect 'back at the saved spot' bot.log "the bot coming back"
  ! grep -q 'ArborBot runs Arbor' "$LOG" || { echo "the vanilla-protocol bot was taken for an Arbor client" >&2; exit 1; }
  ! grep -q 'permission check unavailable' "$LOG" || { echo "permission check failed on the real server" >&2; exit 1; }
  ! grep -q '/poke run by ArborBot' "$LOG" || { echo "non-operator could run /poke" >&2; exit 1; }
  ! grep -q 'forbidden' <(grep '<ArborBot>' "$LOG") || { echo "cancelled chat was broadcast" >&2; exit 1; }
  expect 'block update at -?[0-9]+, -62, -?[0-9]+ -> state [1-9]' bot.log "a block resync for the kept block"
  expect 'block update at -?[0-9]+, -60, -?[0-9]+ -> state 0$' bot.log "an air resync for the refused placement"
fi
wait_for 'tick 600' 120
stop_server 'server stopping after'
grep -E 'arbor' console.log

if [ "${ARBOR_JOIN_BOT:-}" = 1 ]; then
  # Restart on the same world: mod data must still be there.
  start_server console2.log
  wait_for 'server started; hello from arbor' 240
  wait_for 'server start #2 (from mod data)' 10
  python3 -I "$BOT" "$PORT" ArborBot 20 --back > bot2.log 2>&1 &
  BOT_PID=$!
  wait_for 'Hi there, ArborBot' 30
  sleep 2
  echo "tp ArborBot ~20 ~ ~" >&3          # away from the mark; the bot then runs /back
  wait_for 'took ArborBot back from minecraft:overworld' 30
  # Block the marked spot where the bot now stands; /back must refuse and change nothing.
  echo "execute at ArborBot run setblock ~ ~ ~ minecraft:stone" >&3
  wait_for 'mark of ArborBot is blocked (minecraft:stone)' 30
  wait "$BOT_PID" || true
  cat bot2.log
  expect 'got reply: .*is blocked' bot2.log "the blocked-mark reply"
  stop_server 'server stopping after'
  grep -E 'arbor' console2.log | grep -v hooked
fi
trap - EXIT
