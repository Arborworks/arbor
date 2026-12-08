#!/usr/bin/env bash
# Server-side proof of really registered items (design A1, docs/registries-phase0.md "Phase 2-4"), on a fresh
# world in a temp folder, four runs of the real 26.3 server:
#   1. hello-registry loaded: /give works, the bot (a vanilla-protocol client) is sent the new numeric item id;
#      the item is put into an inventory, a chest, a barrel, a shulker box and a dropped item entity
#   2. restart with the mod: the saved item is back in the inventory
#   3. the PLAIN game (no agent, no mod) on the same world: it loads, drops only the unknown stacks (with
#      the game's own warnings), and keeps everything else, also inside the shulker box
#   4. mod loaded again, default join gate: a client without the mod is removed with a readable message
# Usage: JAVA_HOME=<jdk 25> ARBOR_PORT=<port> ARBOR_SERVER_DIR=<empty folder with eula.txt> scripts/run-test-registry.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/hello-registry.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 1
rm -f "$DIR"/mods/*.jar
cp build/jars/hello-registry.jar "$DIR/mods/"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
BOT="$PWD/scripts/join_bot.py"
cd "$DIR"
trap 'arbor_cleanup' EXIT

# ---- 1. mod loaded; the join gate is off for this run (the bot has no mod) ----
export JAVA_TOOL_OPTIONS="-Darbor.registry.grace-ticks=0"
start_server console1.log
wait_for 'Done (' 240
expect 'registered item hello-registry:gem \(id [0-9]+\)' console1.log "the item registered before the freeze"
expect 'registered block hello-registry:marble \(1 state\(s\) from state id 35723' console1.log "the block registered before the freeze, its state appended after the 35723 vanilla states"
GEM_ID=$(sed -n 's/.*registered item hello-registry:gem (id \([0-9]*\)).*/\1/p' console1.log | head -1)
python3 -I "$BOT" "$PORT" ArborBot 30 --items > bot1.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
sleep 2
echo "clear ArborBot" >&3
echo "give ArborBot minecraft:diamond 5" >&3
echo "give ArborBot hello-registry:gem 3" >&3
wait_for 'Gave 3 \[item.hello-registry.gem\] to ArborBot' 30
echo "give ArborBot minecraft:stone 7" >&3
echo 'setblock 0 -60 0 minecraft:chest{Items:[{Slot:0,id:"hello-registry:gem",count:2},{Slot:1,id:"minecraft:gold_ingot",count:4}]}' >&3
echo 'setblock 8 -60 8 minecraft:barrel{Items:[{Slot:0,id:"hello-registry:gem",count:1}]}' >&3
echo 'give ArborBot minecraft:shulker_box[container=[{slot:0,item:{id:"hello-registry:gem",count:1}},{slot:1,item:{id:"minecraft:gold_ingot",count:3}}]] 1' >&3
echo 'summon minecraft:item 5 -60 5 {Item:{id:"hello-registry:gem",count:1},Tags:["gemdrop"]}' >&3
echo 'summon minecraft:item 6 -60 5 {Item:{id:"minecraft:apple",count:1},Tags:["applekeep"]}' >&3
echo "gem ArborBot" >&3
wait_for 'gave 1 x hello-registry:gem (registered item) to ArborBot' 30
# the registered block, with vanilla neighbours in the same section (EXPERIMENTAL; "Phase 0 for blocks")
echo "setblock 10 -60 10 hello-registry:marble" >&3
echo "setblock 11 -60 10 minecraft:diamond_block" >&3
echo "setblock 10 -59 10 minecraft:gold_block" >&3
echo "setblock 10 -40 10 hello-registry:marble" >&3
echo "setblock 11 -40 10 minecraft:iron_block" >&3
wait_for 'Changed the block at 11, -40, 10' 30
echo "execute if block 10 -60 10 hello-registry:marble run say MARBLE-PLACED" >&3
wait_for 'MARBLE-PLACED' 30
sleep 3
echo "save-all flush" >&3
wait_for 'Saved the game' 60
wait "$BOT_PID" || true
cat bot1.log
expect "container 0 slot 37 set: 3x item#$GEM_ID \{\}" bot1.log "the bot receiving the new numeric id $GEM_ID (a vanilla client has no such item)"
stop_server
echo "proof: registered hello-registry:gem got id $GEM_ID, /give and the API give work, the vanilla-protocol bot is sent item#$GEM_ID"

# ---- 2. restart with the mod: the saved item is back ----
start_server console2.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 12 --items > bot2.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
sleep 4
echo "data get block 0 -60 0 Items" >&3
wait_for '0, -60, 0 has the following block data: .*hello-registry:gem' 30
echo "execute if block 10 -60 10 hello-registry:marble if block 10 -40 10 hello-registry:marble run say MARBLE-SURVIVED" >&3
wait_for 'MARBLE-SURVIVED' 30
wait "$BOT_PID" || true
cat bot2.log
expect "container 0 slot [0-9]+: 4x item#$GEM_ID \{\}" bot2.log "the saved gems back in the inventory after a restart with the mod"
stop_server
echo "proof: after a restart with the mod the registered item is back in the inventory and the chest, and the registered block is still placed (two sections)"

# ---- 3. the plain game on the same world: mod removed ----
unset JAVA_TOOL_OPTIONS
start_server_vanilla console3.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 14 --items > bot3.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
sleep 4
echo "data get entity ArborBot Inventory" >&3
echo "data get block 0 -60 0 Items" >&3
echo "data get block 8 -60 8 Items" >&3
echo "execute if entity @e[tag=gemdrop] run say GEMDROP-PRESENT" >&3
echo "execute if entity @e[tag=applekeep] run say APPLE-PRESENT" >&3
wait_for 'APPLE-PRESENT' 30
echo "execute if block 10 -60 10 minecraft:air if block 10 -40 10 minecraft:air run say MARBLE-GONE" >&3
echo "execute if block 11 -60 10 minecraft:diamond_block if block 10 -59 10 minecraft:gold_block if block 11 -40 10 minecraft:iron_block run say NEIGHBOURS-KEPT" >&3
echo "execute if block 8 -60 8 minecraft:barrel if block 0 -60 0 minecraft:chest run say CONTAINERS-KEPT" >&3
echo "execute if block 0 -61 0 minecraft:grass_block if block 0 -64 0 minecraft:bedrock run say TERRAIN-KEPT" >&3
wait_for 'TERRAIN-KEPT' 30
wait "$BOT_PID" || true
cat bot3.log
expect 'container 0 slot [0-9]+: 5x item#1012' bot3.log "the diamonds kept"
expect 'Unknown registry key in ResourceKey\[minecraft:root / minecraft:item\]: hello-registry:gem' console3.log "the game's own warning for the unknown item"
expect 'ArborBot has the following entity data: .*minecraft:diamond.*minecraft:stone.*minecraft:shulker_box' console3.log "the other inventory stacks kept"
expect 'minecraft:container.*gold_ingot' console3.log "the shulker box kept its other contents"
! grep -E 'ArborBot has the following entity data' console3.log | grep -q 'hello-registry' || { echo "the unknown item survived on the plain game?" >&2; exit 1; }
expect '0, -60, 0 has the following block data: \[\{count: 4, Slot: 1b, id: "minecraft:gold_ingot"\}\]' console3.log "the chest kept the gold"
expect '8, -60, 8 has the following block data: \[\]' console3.log "the barrel loaded (empty: only the unknown item was in it)"
! grep -q 'GEMDROP-PRESENT' console3.log || { echo "the dropped unknown item survived on the plain game?" >&2; exit 1; }
expect 'Recoverable errors when loading section .*Unknown registry key in ResourceKey\[minecraft:root / minecraft:block\]: hello-registry:marble.*using default' console3.log "the game's own error for the unknown block (the section is read, the block becomes the default, air)"
expect 'MARBLE-GONE' console3.log "both unknown blocks became air on the plain game"
expect 'NEIGHBOURS-KEPT' console3.log "the vanilla blocks next to them, in the same sections, were kept"
expect 'CONTAINERS-KEPT' console3.log "the chest and barrel were kept"
! grep '/ERROR\]' console3.log | grep -v 'Recoverable errors when loading section' | grep -q . || { echo "the plain game logged an unexpected ERROR" >&2; exit 1; }
! grep -q 'Exception' console3.log || { echo "the plain game logged an exception" >&2; exit 1; }
! grep -q '\[arbor' console3.log || { echo "the plain game ran the agent" >&2; exit 1; }
stop_server
echo "proof: mod removed, the plain game loaded the world: only the unknown stacks were dropped (warned), everything else stayed, no crash"
echo "proof: mod removed, the plain game turned the unknown block into air (logged as a recoverable section error) and kept every other block, container and the terrain"

# ---- 4. a client without the mod is removed with a readable message (default grace) ----
start_server console4.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 12 > bot4.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
wait_for 'removing ArborBot: This server needs the Arbor client with its registered items (hello-registry:gem,block hello-registry:marble)' 30
wait_for 'ArborBot lost connection: This server needs the Arbor client' 10
wait "$BOT_PID" || true
stop_server
echo "proof: a client without the registered items is removed with a readable message"
trap - EXIT
echo "registry check: PASS"
