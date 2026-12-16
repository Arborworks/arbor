#!/usr/bin/env bash
# Proves the pets AI pack on a real 26.3 server (no bot needed; the console drives HelloArbor's /arborai* commands):
# entity load / unload / remove events, per-entity data in a side file (never in the entity's saved data), cleanup on
# removal, pathfinding (moveTo), and the owner / sitting fields of a tameable mob. Then the removal proof: the saved
# world holds no Arbor key, and the plain game (no agent, no mods) loads it with no warning and still sees the wolf's
# owner and sitting flag (vanilla data).
#
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> ARBOR_SERVER_DIR=<folder with the accepted eula.txt> \
#     [ARBOR_PORT=<free port>] scripts/run-pets-ai-test.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
: "${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR to the test server folder}"
DIR="$ARBOR_SERVER_DIR"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/arbor-agent.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 1   # offline mode: one join bot keeps the level ticking (a level with no player stops ticking entities after 15 s)
rm -rf "$DIR/world" "$DIR/arbor-data" "$DIR"/mods/*.jar "$DIR"/mods/data-hello
cp build/jars/hello-arbor.jar "$DIR/mods/"
sed -i "/^pause-when-empty-seconds=/d" "$DIR/server.properties"; echo "pause-when-empty-seconds=-1" >> "$DIR/server.properties"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
REPO="$PWD"
OWNER=00000000-0000-4000-8000-0000000a1b2c
cd "$DIR"
trap arbor_cleanup EXIT
TAGGED='{Tags:["aitest"]}'
in_overworld() { echo "execute in minecraft:overworld positioned $1 -60 $2 run $3" >&3; }

start_server console.log
wait_for 'server started; hello from arbor' 240
BOT_PID=""
trap '[ -z "$BOT_PID" ] || kill "$BOT_PID" 2>/dev/null; arbor_cleanup' EXIT
python3 -I "$REPO/scripts/join_bot.py" "$PORT" AiBot 900 > bot.log 2>&1 &
BOT_PID=$!
wait_for 'AiBot joined the game' 60
# no player is online and a chunk nobody loads has no tracked entities: force-load the spawn chunk first
echo "forceload add 0 0" >&3
wait_for 'Marked chunk' 30
sleep 3
# ---- a pig and a wolf at spawn; data in the side file ----
in_overworld 0 0 "summon minecraft:pig ~ ~ ~ $TAGGED"
in_overworld 3 0 "summon minecraft:wolf ~ ~ ~ $TAGGED"
wait_for 'ai load minecraft:pig' 60
wait_for 'ai load minecraft:wolf' 60
echo arboraidata >&3
wait_for 'ai data set minecraft:wolf' 30
wait_for 'ai known 2' 30
PIG=$(grep -m1 'ai data set minecraft:pig' console.log | sed -E 's/.*pig ([0-9a-f-]{36}).*/\1/')
WOLF=$(grep -m1 'ai data set minecraft:wolf' console.log | sed -E 's/.*wolf ([0-9a-f-]{36}).*/\1/')
FILE="arbor-data/hello-arbor/entities"
[ -f "$FILE/$PIG.properties" ] && [ -f "$FILE/$WOLF.properties" ] || { echo "FAIL: no per-entity data files" >&2; exit 1; }
echo "proof: per-entity data is a side file per uuid: $(ls $FILE | tr '\n' ' ')"
# ---- pathfinding ----
echo arboraipos >&3
wait_for 'ai pos minecraft:pig x=' 30
X0=$(grep 'ai pos minecraft:pig' console.log | tail -1 | sed -E 's/.*x=(-?[0-9]+).*/\1/')
echo "arboraigo -8" >&3
wait_for 'ai moveTo true' 30
for _ in $(seq 1 60); do
  echo "arboraigo -8" >&3; sleep 1   # re-issued each second, as a mod's upkeep does: the pig's own goals may replace a path
  echo arboraipos >&3; sleep 1
  X1=$(grep 'ai pos minecraft:pig' console.log | tail -1 | sed -E 's/.*x=(-?[0-9]+).*/\1/')
  [ "$((X0 - X1))" -ge 6 ] && break
done
[ "$((X0 - X1))" -ge 6 ] || { echo "FAIL: the pig did not walk (x $X0 -> $X1)" >&2; exit 1; }
echo "proof: moveTo walked the pig by the game's own navigation: x $X0 -> $X1 (a wolf is not a pig; moveTo(non-mob) false is in the unit checks)"
echo arboraistop >&3
wait_for 'ai stopMoving minecraft:pig true' 30
# ---- owner and sitting (vanilla fields) ----
echo "arboraiown $OWNER" >&3
wait_for 'ai tame minecraft:wolf tameable true setOwner true setSitting true owner '"$OWNER"' sitting true' 30
wait_for 'ai tame minecraft:pig tameable false setOwner false setSitting false owner none sitting false' 30
echo "data get entity @e[type=minecraft:wolf,tag=aitest,limit=1]" >&3
wait_for 'has the following entity data' 30
grep -q 'Sitting: 1b' console.log && grep -q 'Owner: \[I; 0, 16384, -2147483648, 662316' console.log \
  || { echo "FAIL: the wolf's own NBT lacks the owner or sitting flag" >&2; grep -m3 'has the following entity data' console.log >&2; exit 1; }
echo "proof: the game's own saved data holds the owner and Sitting: 1b (vanilla data, valid without Arbor)"
echo "data get entity @e[type=minecraft:pig,tag=aitest,limit=1]" >&3
for _ in $(seq 1 30); do [ "$(grep -c 'has the following entity data' console.log)" -ge 2 ] && break; sleep 1; done
! grep 'minecraft:pig' console.log | grep 'has the following entity data' | grep -iqE 'arbor|hello-minecraft|note' \
  || { echo "FAIL: Arbor data is in the pig's NBT" >&2; exit 1; }
echo "proof: the pig's live NBT carries no Arbor key and no mod data"
# ---- load / unload on a chunk that unloads and loads again ----
echo "forceload add 1000 1000" >&3
wait_for 'Marked chunk' 30
sleep 2
PIG_LOADS=$(grep -c 'ai load minecraft:pig' console.log || true)
in_overworld 1000 1000 "summon minecraft:pig ~ ~ ~ $TAGGED"
# wait for the new pig's load event (the chunk at 1000,1000 may still be generating on a busy machine)
for _ in $(seq 1 60); do [ "$(grep -c 'ai load minecraft:pig' console.log || true)" -gt "$PIG_LOADS" ] && break; sleep 1; done
[ "$(grep -c 'ai load minecraft:pig' console.log || true)" -gt "$PIG_LOADS" ] || { echo "FAIL: the pig at 1000,1000 never loaded" >&2; exit 1; }
echo arboraidata >&3
wait_for 'ai known 3' 30
FAR=$(grep 'ai data set minecraft:pig' console.log | tail -1 | sed -E 's/.*pig ([0-9a-f-]{36}).*/\1/')
echo "forceload remove 1000 1000" >&3
wait_for "ai unload minecraft:pig $FAR data=hello-minecraft:pig" 60
echo "proof: unload event for the far pig, its data readable inside it"
echo "forceload add 1000 1000" >&3
wait_for "ai load minecraft:pig $FAR data=hello-minecraft:pig" 60
echo "proof: load event when its chunk came back, with the record found by uuid"
# ---- removal: death deletes the record ----
echo "kill @e[type=minecraft:pig,tag=aitest,x=1000,z=1000,distance=..40]" >&3
wait_for "ai remove minecraft:pig $FAR data=hello-minecraft:pig" 60
sleep 1
[ ! -e "$FILE/$FAR.properties" ] || { echo "FAIL: the record of a removed entity is still there" >&2; exit 1; }
[ -f "$FILE/$PIG.properties" ] || { echo "FAIL: another entity's record vanished" >&2; exit 1; }
echo "proof: the removed pig's record was deleted after the remove event; the others stayed"
echo "save-all flush" >&3
wait_for 'Saved the game' 60
python3 -I "$REPO/scripts/check-world-clean.py" "$DIR/world" --chunks-only arbor hello-minecraft \
  || { echo "FAIL: the saved world holds an Arbor key or mod data" >&2; exit 1; }
echo "proof: no region or entity file of the saved world holds an 'arbor' or mod data string (level.dat only names the enabled data pack)"
kill "$BOT_PID" 2>/dev/null || true; wait "$BOT_PID" 2>/dev/null || true; BOT_PID=""
stop_server 'server stopping after'
# ---- restart: the records survived, load fires for the chunk-loaded entities ----
start_server console2.log
wait_for 'server started; hello from arbor' 240
wait_for "ai load minecraft:pig $PIG data=hello-minecraft:pig" 60
wait_for "ai load minecraft:wolf $WOLF data=hello-minecraft:wolf" 60
echo "proof: after a restart the load event found both records (pig and wolf)"
stop_server 'server stopping after'
# ---- removal: the plain game ----
start_server_vanilla console3.log
wait_for 'Done (' 240
# The plain game answers "No entity was found" until the wolf's chunk is loaded, which on a busy machine is later than "Done":
# ask again every 2 s (one command per try) until the entity is found.
for _ in $(seq 1 $(( 15 * ${ARBOR_WAIT_SCALE:-3} ))); do
  echo "data get entity @e[type=minecraft:wolf,tag=aitest,limit=1]" >&3
  sleep 2
  grep -q 'has the following entity data' console3.log && break
done
wait_for 'has the following entity data' 30
grep -q 'Sitting: 1b' console3.log && grep -q 'Owner: \[I; 0, 16384, -2147483648, 662316' console3.log \
  || { echo "FAIL: the plain game lost the owner or sitting flag" >&2; exit 1; }
stop_server
! grep -q '\[arbor' console3.log || { echo "the plain game ran the agent" >&2; exit 1; }
! grep -E '/WARN\]|/ERROR\]|Exception|Failed to|Missing|Unknown entity' console3.log \
  | grep -vE 'OFFLINE/INSECURE|no attempt to authenticate|While this makes the game|"online-mode"' \
  | grep -vE 'Minecraft Services Discovery|minecraftservices\.com|MinecraftClientException: Services are unavailable|Missing data pack arbor/hello-arbor' \
  | grep . || { echo "FAIL: the plain game warned about the world" >&2; exit 1; }
echo "proof: without Arbor the world loads with no warning; the wolf still has its owner and sits (vanilla data); the pigs are ordinary pigs"
trap - EXIT
echo "pets AI pack: PASS"
