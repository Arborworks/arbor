#!/usr/bin/env bash
# Server-side proof of really registered items (design A1, docs/registries-phase0.md "Phase 2-4") and of their
# lossless saving (stand-ins, docs/hooks.md "Lossless registered items"), on a fresh world in a temp folder,
# six runs of the real 26.3 server:
#   1. hello-registry loaded: /give works, the bot (a vanilla-protocol client) is sent the new numeric item id;
#      the item is put into the inventory (plain, and with components), the ender chest, a chest (also inside
#      a nested shulker box), a barrel, a shulker box block, a shulker box item, a dropped item entity and
#      an item frame
#   2. restart with the mod: every one of them is a REGISTERED item again, components intact
#   3. the PLAIN game (no agent, no mod) on the same world: it loads without a single warning, and every
#      stack is a stand-in (amethyst shard named "Hello gem"), nothing dropped
#   4. (same plain run) what the plain game saved is read by:
#   5. the mod added again: the stand-ins are registered items again
#   6. mod loaded, default gate: a client without the mod is refused at login (configuration phase) with a
#      readable message, before the player is placed in the world or any inventory is sent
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

# With the mod loaded: every place we filled holds a REGISTERED item (the item predicate only matches the
# real registry item, not a stand-in), with its components. $1 = console log.
registered_checks() {
  local log=$1
  echo 'execute if items entity ArborBot enderchest.0 hello-registry:gem run say CHK-ENDER' >&3
  echo 'execute if items entity ArborBot container.* hello-registry:gem[custom_data={mine:1b},custom_name="Named"] run say CHK-COMPONENTS' >&3
  echo 'execute if items block 0 -60 0 container.0 hello-registry:gem run say CHK-CHEST' >&3
  echo 'execute if items block 0 -60 0 container.2 minecraft:shulker_box run say CHK-NESTED-OUTER' >&3
  echo 'execute if items block 8 -60 8 container.0 hello-registry:gem run say CHK-BARREL' >&3
  echo 'execute if items block 0 -60 16 container.0 hello-registry:gem run say CHK-SHULKERBLOCK' >&3
  echo 'execute if items entity @e[tag=gemdrop,limit=1] contents hello-registry:gem run say CHK-DROPPED' >&3
  echo 'execute if items entity @e[tag=gemframe,limit=1] contents hello-registry:gem run say CHK-FRAME' >&3
  echo 'clear ArborBot hello-registry:gem 0' >&3
  echo 'clear ArborBot minecraft:amethyst_shard 0' >&3
  for c in CHK-ENDER CHK-COMPONENTS CHK-CHEST CHK-NESTED-OUTER CHK-BARREL CHK-SHULKERBLOCK CHK-DROPPED CHK-FRAME; do
    wait_for "\\[Server\\] $c" 30
  done
  wait_for 'Found 6 matching item(s) on player ArborBot' 30
  wait_for 'No items were found on player ArborBot' 30
  echo 'data get block 0 -60 0 Items[2]' >&3
  echo 'execute if items block 0 -60 0 container.2 minecraft:shulker_box[container=[{slot:0,item:{id:"hello-registry:gem",count:5}}]] run say CHK-NESTED-INNER' >&3
  wait_for "\\[Server\\] CHK-NESTED-INNER" 30
}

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
echo 'give ArborBot hello-registry:gem[custom_name="Named",custom_data={mine:1b}] 2' >&3
echo 'item replace entity ArborBot enderchest.0 with hello-registry:gem 4' >&3
echo 'setblock 0 -60 16 minecraft:shulker_box{Items:[{Slot:0,id:"hello-registry:gem",count:6}]}' >&3
echo 'summon minecraft:item_frame 12 -60 12 {Item:{id:"hello-registry:gem",count:1},Tags:["gemframe"],Facing:1b,block_pos:[I;12,-60,12]}' >&3
echo "give ArborBot minecraft:stone 7" >&3
echo 'setblock 0 -60 0 minecraft:chest{Items:[{Slot:0,id:"hello-registry:gem",count:2},{Slot:1,id:"minecraft:gold_ingot",count:4},{Slot:2,id:"minecraft:shulker_box",count:1,components:{"minecraft:container":[{slot:0,item:{id:"hello-registry:gem",count:5}}]}}]}' >&3
echo 'setblock 8 -60 8 minecraft:barrel{Items:[{Slot:0,id:"hello-registry:gem",count:1}]}' >&3
echo 'give ArborBot minecraft:shulker_box[container=[{slot:0,item:{id:"hello-registry:gem",count:1}},{slot:1,item:{id:"minecraft:gold_ingot",count:3}}]] 1' >&3
echo 'summon minecraft:item 5 -60 5 {Item:{id:"hello-registry:gem",count:1},Age:-32768s,PickupDelay:32767s,Tags:["gemdrop"]}' >&3
echo 'summon minecraft:item 6 -60 5 {Item:{id:"minecraft:apple",count:1},Age:-32768s,PickupDelay:32767s,Tags:["applekeep"]}' >&3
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
registered_checks console2.log
echo "execute if block 10 -60 10 hello-registry:marble if block 10 -40 10 hello-registry:marble run say MARBLE-SURVIVED" >&3
wait_for 'MARBLE-SURVIVED' 30
wait "$BOT_PID" || true
cat bot2.log
expect "container 0 slot [0-9]+: 4x item#$GEM_ID \{\}" bot2.log "the saved gems back in the inventory after a restart with the mod"
! grep -q 'Unknown registry key' console2.log || { echo "unknown-key warning with the mod loaded" >&2; exit 1; }
stop_server
echo "proof: after a restart with the mod the registered items are back as REGISTERED items (inventory, components, ender chest, chest, nested shulker, barrel, shulker box, dropped item, item frame), and the registered block is still placed (two sections)"
# ---- 3. the plain game on the same world: mod removed ----
unset JAVA_TOOL_OPTIONS
start_server_vanilla console3.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 14 --items > bot3.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
sleep 4
echo "data get entity ArborBot Inventory" >&3
echo "data get entity ArborBot EnderItems" >&3
echo "data get block 0 -60 0 Items" >&3
echo "data get block 8 -60 8 Items" >&3
echo "data get block 0 -60 16 Items" >&3
echo "data get entity @e[tag=gemdrop,limit=1] Item" >&3
echo "data get entity @e[tag=gemframe,limit=1] Item" >&3
echo "execute if entity @e[tag=gemdrop] run say GEMDROP-PRESENT" >&3
echo "execute if entity @e[tag=gemframe] run say GEMFRAME-PRESENT" >&3
echo "execute if entity @e[tag=applekeep] run say APPLE-PRESENT" >&3
echo 'execute if items entity ArborBot container.* minecraft:amethyst_shard[custom_data={arbor_reg:"hello-registry:gem",mine:1b},custom_name="Named"] run say PLAIN-COMPONENTS' >&3
wait_for 'APPLE-PRESENT' 30
wait_for 'PLAIN-COMPONENTS' 30
wait_for 'GEMFRAME-PRESENT' 30
echo "execute if block 10 -60 10 minecraft:air if block 10 -40 10 minecraft:air run say MARBLE-GONE" >&3
echo "execute if block 11 -60 10 minecraft:diamond_block if block 10 -59 10 minecraft:gold_block if block 11 -40 10 minecraft:iron_block run say NEIGHBOURS-KEPT" >&3
echo "execute if block 8 -60 8 minecraft:barrel if block 0 -60 0 minecraft:chest run say CONTAINERS-KEPT" >&3
echo "execute if block 0 -61 0 minecraft:grass_block if block 0 -64 0 minecraft:bedrock run say TERRAIN-KEPT" >&3
wait_for 'TERRAIN-KEPT' 30
wait "$BOT_PID" || true
cat bot3.log
expect 'container 0 slot [0-9]+: 5x item#1012' bot3.log "the diamonds kept"
expect 'GEMDROP-PRESENT' console3.log "the dropped item entity kept (as a stand-in)"
expect 'ArborBot has the following entity data: .*minecraft:diamond.*minecraft:stone.*minecraft:shulker_box' console3.log "the other inventory stacks kept"
expect 'ArborBot has the following entity data: .*minecraft:amethyst_shard.*arbor_reg: "hello-registry:gem"' console3.log "the inventory holds stand-ins carrying the identity"
expect 'item_name": "Hello gem"' console3.log "the stand-in is named like the item"
expect 'minecraft:container.*gold_ingot' console3.log "the shulker box kept its other contents"
expect 'ArborBot has the following entity data: .*"minecraft:container": \[\{item: \{components: \{.*arbor_reg.*id: "minecraft:shulker_box"' console3.log "the shulker box item holds the stand-in"
expect '0, -60, 0 has the following block data: .*gold_ingot' console3.log "the chest kept the gold"
expect '0, -60, 0 has the following block data: .*amethyst_shard.*arbor_reg' console3.log "the chest holds the stand-in (nested shulker too)"
expect '8, -60, 8 has the following block data: .*count: 1, Slot: 0b, id: "minecraft:amethyst_shard"' console3.log "the barrel holds the stand-in"
expect '0, -60, 16 has the following block data: .*count: 6, Slot: 0b, id: "minecraft:amethyst_shard"' console3.log "the shulker box block holds the stand-in"
expect 'ArborBot has the following entity data: .*count: 4, Slot: 0b, id: "minecraft:amethyst_shard"' console3.log "the ender chest holds the stand-in"
! grep 'Unknown registry key' console3.log | grep -v 'minecraft:block' | grep -q . || { echo "the plain game warned about an unknown key: a registered item was written as itself" >&2; exit 1; }
! grep -q 'Serialization errors' console3.log || { echo "the plain game reported serialization errors" >&2; exit 1; }
! grep 'WARN\]' console3.log | grep -vE 'OFFLINE|authenticate|hackers|online-mode|moved too quickly|Can.t keep up' | grep -q . || { grep 'WARN\]' console3.log >&2; echo "the plain game logged a WARN" >&2; exit 1; }
expect 'Recoverable errors when loading section .*Unknown registry key in ResourceKey\[minecraft:root / minecraft:block\]: hello-registry:marble.*using default' console3.log "the game's own error for the unknown block (the section is read, the block becomes the default, air)"
expect 'MARBLE-GONE' console3.log "both unknown blocks became air on the plain game"
expect 'NEIGHBOURS-KEPT' console3.log "the vanilla blocks next to them, in the same sections, were kept"
expect 'CONTAINERS-KEPT' console3.log "the chest and barrel were kept"
! grep '/ERROR\]' console3.log | grep -v 'Recoverable errors when loading section' | grep -q . || { echo "the plain game logged an unexpected ERROR" >&2; exit 1; }
! grep -q 'Exception' console3.log || { echo "the plain game logged an exception" >&2; exit 1; }
! grep -q '\[arbor' console3.log || { echo "the plain game ran the agent" >&2; exit 1; }
echo "save-all flush" >&3
wait_for 'Saved the game' 60
stop_server
echo "proof: mod removed, the plain game loaded the world without one warning: every registered item is a stand-in (named, identity in custom_data), nothing dropped, no crash"
echo "proof: mod removed, the plain game turned the unknown block into air (logged as a recoverable section error) and kept every other block, container and the terrain"

# ---- 5. the mod added again: stand-ins become registered items ----
export JAVA_TOOL_OPTIONS="-Darbor.registry.grace-ticks=0"
start_server console5.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 12 --items > bot5.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
sleep 4
registered_checks console5.log
wait "$BOT_PID" || true
! grep -q 'Unknown registry key' console5.log || { echo "unknown-key warning with the mod re-added" >&2; exit 1; }
stop_server
unset JAVA_TOOL_OPTIONS
echo "proof: mod added again, the plain game's stand-ins are REGISTERED items again (inventory, components, ender chest, chest, nested shulker, barrel, shulker box, dropped item, item frame)"

# ---- 6. a client without the mod is refused at LOGIN (configuration phase), default grace ----
start_server console6.log
wait_for 'Done (' 240
python3 -I "$BOT" "$PORT" ArborBot 12 --items > bot6.log 2>&1 &
BOT_PID=$!
wait_for 'refusing ArborBot at login, before any item is sent: This server needs the Arbor client with its registered items (hello-registry:gem,block hello-registry:marble)' 30
# The reason is proven by the refusal line above; the vanilla disconnect line races and sometimes says only
# "Disconnected", so wait for the disconnect itself.
wait_for 'ArborBot (.*) lost connection: ' 10
wait "$BOT_PID" || true
cat bot6.log
! grep -q 'ArborBot joined the game' console6.log || { echo "the refused client joined the game" >&2; exit 1; }
! grep -q 'logged in with entity id' console6.log || { echo "the refused client was placed in the world" >&2; exit 1; }
! grep -q 'container 0 slot' bot6.log || { echo "the refused client was sent inventory items" >&2; exit 1; }
! grep -q 'removing ArborBot' console6.log || { echo "the late in-game gate fired: the login gate should have been first" >&2; exit 1; }
stop_server
echo "proof: a client without the registered items is refused at login (configuration phase) with a readable message, before it is placed in the world or sent a single item"
trap - EXIT
echo "registry check: PASS"
