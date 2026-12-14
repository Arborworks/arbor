#!/usr/bin/env bash
# Proves virtual blocks (design A0 phase 1b, docs/design-registries.md) on a real 26.3 server with the agent, on
# scratch worlds only (never a real save). Needs build/jars/arbor-agent.jar and build/vblock-test-mods/vblock-demo.jar
# (./gradlew jars vblockTestMods).
#
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> ARBOR_SERVER_DIR=<empty folder with the accepted eula.txt> \
#     [ARBOR_PORT=<port>] scripts/run-test-vblocks.sh
#
# 1. Placing from the mod's items with real use-item-on-block packets (stand-in state + record; a handler picks the
#    spinner's facing from the yaw), use dispatch, breaking (mod item dropped, not the stand-in's; creative: none unless
#    the spec says so), the records file on disk.
# 2. Stale records: /setblock: the record is dropped and the block left alone. A piston does not move a virtual block and TNT does
#    not destroy one (no laundering into the stand-in, no stand-in item).
#    Also the world-API calls the mod uses (blockState, setBlockState onlyIfReplaceable, isContainer).
# 3. kill -9 with unsaved blocks and a burst of placements: every records file still parses, records whose block was
#    lost with the unsaved chunk are dropped, records of saved blocks are kept.
# 4. A copy of the world folder together with arbor-data keeps the records; a copy without arbor-data has plain blocks.
# 5. The mod removed (plain game): the world loads without a warning, the blocks are plain stand-ins.
# Loopback only (127.0.0.1), offline mode; every server is stopped by its own PID.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
: "${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR to the test server folder}"
DIR="$ARBOR_SERVER_DIR"
PORT="${ARBOR_PORT:-25810}"
source "$HERE/scripts/test-server-lib.sh"

arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
arbor_prepare_dir "$DIR" "$PORT" 1
rm -f "$DIR"/mods/*.jar
cp "$HERE/build/vblock-test-mods/vblock-demo.jar" "$DIR/mods/"
sed -i "/^pause-when-empty-seconds=/d" "$DIR/server.properties"; echo "pause-when-empty-seconds=-1" >> "$DIR/server.properties"
export ARBOR_AGENT="$HERE/build/jars/arbor-agent.jar"
BOT=(python3 -I "$HERE/scripts/join_bot.py" "$PORT" VbBot)
cd "$DIR"
trap arbor_cleanup EXIT

c() { echo "$*" >&3; }
cue() { c "tellraw VbBot \"arbor-cue $*\""; }
mark() { wc -l < "$LOG"; }
since() { tail -n +"$(( $1 + 1 ))" "$LOG"; }
ask() { local m; m=$(mark); c "$1"; for _ in $(seq 1 $(( ${3:-20} * ${ARBOR_WAIT_SCALE:-3} ))); do since "$m" | grep -q -- "$2" && return 0; sleep 0.33; done; echo "no '$2' after: $1" >&2; since "$m" | tail -5 >&2; exit 1; }
REC="arbor-data/vblock-demo/blocks/minecraft_overworld"
wait_file() { for _ in $(seq 1 $(( 30 * ${ARBOR_WAIT_SCALE:-3} ))); do grep -q -- "$2" "$1" 2>/dev/null && return 0; sleep 0.33; done; echo "file $1 never had $2" >&2; exit 1; }
CRATE='minecraft:emerald_block[custom_data={arbor_id:"vblock-demo:crate"}]'
SPIN='minecraft:crafter[custom_data={arbor_id:"vblock-demo:spinner"}]'

# ---------------------------------------------------------------- 1. fresh world: place, use, break
start_server console.log
wait_for 'game version 26.3 -> hook table server-26.3' 60
wait_for 'loaded: virtual blocks vblock-demo:crate, vblock-demo:spinner' 60
wait_for 'virtual block records: 0 read' 20
wait_for 'Done (' 240
"${BOT[@]}" 900 --events > bot.log 2>&1 &
BOT_PID=$!
wait_for 'VbBot joined the game' 40
c "difficulty peaceful"
c "tp VbBot 0.5 -60 0.5 0 0"; sleep 2
c "execute as VbBot run vbtest give"
wait_for 'gave 4 x vblock-demo:spinner' 20
c "clear VbBot"
c "item replace entity VbBot hotbar.0 with $CRATE 8"
cue useon 2 -1 0
wait_for 'VbBot placed vblock-demo:crate at minecraft:overworld 2, -60, 0' 20
ask "vbtest at 2 -60 0" 'VB at vblock-demo:crate minecraft:emerald_block' 10
c "item replace entity VbBot hotbar.0 with $SPIN 8"
cue useon 3 -1 0
wait_for 'VB place spinner facing south' 20
wait_for 'VbBot placed vblock-demo:spinner at minecraft:overworld 3, -60, 0' 20
ask "execute if block 3 -60 0 minecraft:crafter[orientation=south_up] run say SPIN-STATE-OK" 'SPIN-STATE-OK' 10
ask "vbtest at 3 -60 0" 'VB at vblock-demo:spinner minecraft:crafter' 10
wait_file "$REC/r.0.0.json" 'vblock-demo:spinner'
cat "$REC/r.0.0.json"
[ -z "$(ls "$REC" | grep -E '\.tmp$' || true)" ] || { echo "a temp file was left" >&2; exit 1; }
echo "proof: the game placed the stand-ins, the handler set the spinner's facing (south), the records are on disk in arbor-data (no temp file left)"
# a plain stand-in item places a plain block with no record
c "item replace entity VbBot hotbar.0 with minecraft:emerald_block 4"
cue useon 4 -1 0
sleep 2
ask "execute if block 4 -60 0 minecraft:emerald_block run say PLAIN-PLACED" 'PLAIN-PLACED' 10
ask "vbtest at 4 -60 0" 'VB at none' 10
echo "proof: a plain emerald block item places a plain block, no record"
# use dispatch, empty hand
c "item replace entity VbBot hotbar.0 with minecraft:air"
cue useon 2 0 0
wait_for 'VB use crate at minecraft:overworld 2, -60, 0' 20
echo "proof: right-clicking the crate reached the mod's handler"
# break: crate (creative, no drop), spinner (dropInCreative)
c "kill @e[type=item]"
cue break 2 0 0
wait_for 'VbBot broke vblock-demo:crate at minecraft:overworld 2, -60, 0' 20
ask "execute if block 2 -60 0 minecraft:air run say CRATE-AIR" 'CRATE-AIR' 10
ask "vbtest at 2 -60 0" 'VB at none' 10
cue break 3 0 0
wait_for 'VbBot broke vblock-demo:spinner at minecraft:overworld 3, -60, 0' 20
ask "execute if entity @e[type=item,nbt={Item:{id:\"minecraft:crafter\",components:{\"minecraft:custom_data\":{arbor_id:\"vblock-demo:spinner\"}}}}] run say SPIN-DROP-OK" 'SPIN-DROP-OK' 10
c "execute if entity @e[type=item,nbt={Item:{id:\"minecraft:emerald_block\"}}] run say PLAIN-DROP"; sleep 2
if since 0 | grep -q 'PLAIN-DROP$'; then echo "a plain stand-in was dropped" >&2; exit 1; fi
echo "proof: breaking removed the blocks and records; the spinner dropped the mod item (arbor_id kept), nothing plain was dropped"
c "kill @e[type=item]"

# ---------------------------------------------------------------- 2. stale records, world API
ask "vbtest place 6 -60 10" 'VB place true' 10
ask "vbtest at 6 -60 10" 'VB at vblock-demo:crate' 10
c "setblock 6 -60 10 minecraft:air"
ask "vbtest at 6 -60 10" 'VB at none' 10
grep -q 'virtual block record vblock-demo:crate at minecraft:overworld 6, -60, 10 dropped: the world holds minecraft:air' console.log
c "setblock 6 -60 10 minecraft:diamond_block"; sleep 1
ask "execute if block 6 -60 10 minecraft:diamond_block run say LEFT-ALONE" 'LEFT-ALONE' 10
echo "proof: /setblock replaced a virtual block: the record was dropped on the next look, the new block left alone"
# a piston cannot push a virtual block (it would leave a plain stand-in that mines as vanilla)
ask "vbtest place 11 -60 10" 'VB place true' 10
c "setblock 10 -60 10 minecraft:piston[facing=east]"
c "setblock 9 -60 10 minecraft:redstone_block"
sleep 4
ask "execute if block 11 -60 10 minecraft:emerald_block run say STAYED" 'STAYED' 10
ask "execute if block 12 -60 10 minecraft:air run say NOT-PUSHED" 'NOT-PUSHED' 10
ask "vbtest at 11 -60 10" 'VB at vblock-demo:crate' 10
echo "proof: a piston did not move a crate: block and record stayed"
# TNT: a plain block next to it is blasted away (the control), the crate and its record survive, no stand-in item drops
c "kill @e[type=item]"
c "setblock 22 -60 20 minecraft:emerald_block"
ask "vbtest place 24 -60 20" 'VB place true' 10
c "summon tnt 23.5 -60 20.5 {fuse:1}"
sleep 4
ask "execute if block 22 -60 20 minecraft:air run say CONTROL-BLASTED" 'CONTROL-BLASTED' 10
ask "execute if block 24 -60 20 minecraft:emerald_block run say CRATE-SURVIVED" 'CRATE-SURVIVED' 10
ask "vbtest at 24 -60 20" 'VB at vblock-demo:crate' 10
c "execute if entity @e[type=item,nbt={Item:{id:\"minecraft:emerald_block\"}},x=20,y=-62,z=17,dx=10,dy=6,dz=8] run say VB-STANDIN-DROP"; sleep 2
echo "proof: TNT blasted a plain emerald block next to a crate; the crate and its record survived"
if grep -q 'VB-STANDIN-DROP$' "$LOG"; then echo "a virtual block was blasted into its stand-in item" >&2; exit 1; fi
# world API used by the mod
ask "vbtest set 20 -60 20" 'VB set true' 10
ask "vbtest state 20 -60 20" 'VB state minecraft:chest' 10
ask "vbtest container 20 -60 20" 'VB container true' 10
ask "vbtest container 2 -60 2" 'VB container false' 10
ask "vbtest set 20 -60 20" 'VB set false' 10
echo "proof: Server.setBlockState(onlyIfReplaceable), blockState and isContainer behave on a real server (a second set into the chest is refused)"

# ---------------------------------------------------------------- 3. kill -9
c "item replace entity VbBot hotbar.0 with minecraft:air"
for i in 0 1 2 3 4 5 6 7; do c "vbtest place $((30 + i)) -60 30"; done
sleep 3
c "save-all flush"; wait_for 'Saved the game' 60
SAVED=$(ask "vbtest count" 'VB count' 10; since 0 | grep -o 'VB count [0-9]*' | tail -1 | grep -o '[0-9]*$')
echo "saved with $SAVED records"
for i in 0 1 2 3; do c "vbtest place $((40 + i)) -60 30"; done   # placed after the save: the chunk never reaches the disk
sleep 3
wait_file "$REC/r.0.0.json" '"x": 43'
# a burst of placements while the server is killed at a random moment
for i in $(seq 0 150); do c "vbtest place $((50 + i % 15)) -60 $((40 + i / 15))"; done
sleep 0.6
kill -9 "$PID"; wait "$PID" 2>/dev/null || true
exec 3>&-; rm -f console.in; PID=""
kill "$BOT_PID" 2>/dev/null || true
echo "killed -9 the server with unsaved blocks and a burst of placements in flight"
for f in "$REC"/*.json; do python3 -I -c "import json,sys; d=json.load(open(sys.argv[1])); assert d['format']==1 and isinstance(d['blocks'],list); print(sys.argv[1], len(d['blocks']), 'records')" "$f"; done
[ -z "$(ls "$REC" | grep -E '\.bad-' || true)" ] || { echo "a bad file after kill -9" >&2; exit 1; }
start_server console2.log
wait_for 'Done (' 240
wait_for 'virtual block records: [0-9]* read' 30
grep -q 'virtual block records: [0-9]* read$' console2.log || { echo "records not read cleanly" >&2; grep 'virtual block' console2.log >&2; exit 1; }
! grep -q 'unreadable virtual block records' console2.log
c "forceload add 0 0 100 100"; sleep 4
for i in 0 1 2 3 4 5 6 7; do ask "vbtest at $((30 + i)) -60 30" 'VB at vblock-demo:crate' 10; done
echo "proof: after kill -9 every records file parsed, and the 8 crates saved before the kill still are crates"
sleep 8   # the sweep judges every record within a few seconds
for i in 0 1 2 3; do ask "vbtest at $((40 + i)) -60 30" 'VB at none' 10; done
LEFT=$(ask "vbtest count" 'VB count' 10; since 0 | grep -o 'VB count [0-9]*' | tail -1 | grep -o '[0-9]*$')
echo "records after the restart: $LEFT"
[ "$LEFT" = "$SAVED" ] || { echo "expected exactly the $SAVED saved records, got $LEFT" >&2; exit 1; }
echo "proof: records of blocks lost with the unsaved chunks (4 + the burst) were dropped, none points at a missing block; exactly the records saved before the kill remain"
c "save-all flush"; wait_for 'Saved the game' 60
sleep 2
stop_server

# ---------------------------------------------------------------- 4. copies
COPY="$DIR.copy-with"; NOARB="$DIR.copy-without"
rm -rf "$COPY" "$NOARB"; mkdir -p "$COPY" "$NOARB"
for d in "$COPY" "$NOARB"; do cp -a "$DIR/world" "$d/world"; cp -a "$DIR/mods" "$DIR/config" "$DIR/server.properties" "$DIR/eula.txt" "$d/"; done
cp -a "$DIR/arbor-data" "$COPY/arbor-data"
COUNT_ORIG=$(cat "$DIR/$REC"/*.json | grep -c '"id"' || true)
rm -f console.in
cd "$COPY"; start_server console3.log
wait_for 'Done (' 240
wait_for 'virtual block records: [0-9]* read' 30
grep -o 'virtual block records: [0-9]* read' console3.log
grep -q "virtual block records: $COUNT_ORIG read" console3.log || { echo "the copy with arbor-data did not read $COUNT_ORIG records" >&2; exit 1; }
c "forceload add 0 0 100 100"; sleep 3
ask "vbtest at 30 -60 30" 'VB at vblock-demo:crate' 10
stop_server
cd "$NOARB"; start_server console4.log
wait_for 'Done (' 240
wait_for 'virtual block records: [0-9]* read' 30
grep -q 'virtual block records: 0 read' console4.log
c "forceload add 0 0 100 100"; sleep 3
ask "vbtest at 30 -60 30" 'VB at none' 10
ask "execute if block 30 -60 30 minecraft:emerald_block run say PLAIN-STAND-IN" 'PLAIN-STAND-IN' 10
stop_server
echo "proof: a world copy with arbor-data keeps all $COUNT_ORIG records and the crates work; a copy without it has plain emerald blocks and no warning"
rm -rf "$COPY" "$NOARB"

# ---------------------------------------------------------------- 5. the mod removed
cd "$DIR"
rm -f "$DIR"/mods/*.jar
start_server_vanilla console5.log
wait_for 'Done (' 240
ask "execute if block 30 -60 30 minecraft:emerald_block run say PLAIN-CRATE-OK" 'PLAIN-CRATE-OK' 10
if grep -E '^\[[0-9:]+\] \[[^]]*/(WARN|ERROR)\]' console5.log | grep -v 'discovery.minecraftservices.com\|Failed to fetch\|OFFLINE/INSECURE\|no attempt to authenticate\|ability for hackers\|online-mode\|unsafe\|Can.t keep up\|enforce-secure' | grep -iE '.'; then
  echo "the plain game warned about the world" >&2; exit 1
fi
stop_server
echo "proof: mod removed, the plain game loaded the same world: the crates are plain emerald blocks, no warnings"
wait "$BOT_PID" 2>/dev/null || true
trap - EXIT
echo "virtual blocks check: PASS"
