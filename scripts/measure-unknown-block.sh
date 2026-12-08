#!/usr/bin/env bash
# Hand-run measurement (NOT part of check.sh): what the plain 26.3 server does with a saved chunk that holds a block
# the game does not know (docs/registries-phase0.md, "Phase 0 for blocks"). Three runs on a fresh flat world:
#   1. hello-registry loaded: place the registered block (hello-registry:marble) next to vanilla blocks, in the same
#      section, in another section of the same chunk, and in a neighbouring chunk; save; stop.
#   2. the PLAIN game (no agent, no mod) on the same world: record the log and what is at every position.
#   3. the plain game again, after its own save: the same positions (is the loss permanent?). The region file is
#      read with scripts/dump-sections.py before run 2 and after run 3.
# Usage: JAVA_HOME=<jdk 25> MC_SERVER_JAR=<bundler jar> ARBOR_PORT=<port> ARBOR_SERVER_DIR=<empty folder with eula.txt> \
#        scripts/measure-unknown-block.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR}"
PORT="${ARBOR_PORT:-25601}"
ROOT="$PWD"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/hello-registry.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 1
rm -f "$DIR"/mods/*.jar
cp build/jars/hello-registry.jar "$DIR/mods/"
export ARBOR_AGENT="$ROOT/build/jars/arbor-agent.jar"
cd "$DIR"
trap 'arbor_cleanup' EXIT
M=hello-registry:marble

# x y z of the marble blocks and the vanilla blocks around them
place() {
  echo "setblock 0 -60 0 $M" >&3                       # same section as the flat-world layers
  echo "setblock 1 -60 0 minecraft:diamond_block" >&3
  echo "setblock 0 -59 0 minecraft:gold_block" >&3
  echo "setblock 2 -60 0 $M" >&3
  echo "setblock 3 -60 0 minecraft:chest{Items:[{Slot:0,id:\"minecraft:emerald\",count:7}]}" >&3
  echo "setblock 5 -60 5 $M" >&3
  echo "setblock 6 -60 5 minecraft:emerald_block" >&3
  echo "setblock 0 -40 0 $M" >&3                       # another section of the same chunk
  echo "setblock 1 -40 0 minecraft:iron_block" >&3
  echo "setblock 20 -60 0 $M" >&3                      # the neighbouring chunk (chunk 1,0)
  echo "setblock 21 -60 0 minecraft:lapis_block" >&3
  echo "setblock 0 -60 -30 minecraft:redstone_block" >&3  # a chunk without any marble
}
POSITIONS="0,-60,0 1,-60,0 0,-59,0 2,-60,0 3,-60,0 5,-60,5 6,-60,5 0,-40,0 1,-40,0 20,-60,0 21,-60,0 0,-60,-30 0,-61,0 0,-64,0 8,-61,8"
CANDS="air diamond_block gold_block chest emerald_block iron_block lapis_block redstone_block grass_block dirt bedrock"
probe() {
  for p in $POSITIONS; do
    IFS=, read -r x y z <<< "$p"
    for c in $CANDS; do
      echo "execute if block $x $y $z minecraft:$c run say AT $x $y $z $c" >&3
    done
  done
  echo "data get block 3 -60 0 Items" >&3
  echo "say PROBE-DONE" >&3
}

# ---- 1. mod loaded ----
export JAVA_TOOL_OPTIONS="-Darbor.registry.grace-ticks=0"
start_server m1.log
wait_for 'Done (' 240
grep -E 'registered block|registered item' m1.log || true
echo "forceload add -16 -32 40 16" >&3
sleep 4
place
sleep 2
probe
wait_for 'PROBE-DONE' 60
echo "save-all flush" >&3
wait_for 'Saved the game' 60
stop_server
grep -E ' AT ' m1.log | sed 's/.*Server\] //' | sort -u > at1.txt
echo "run 1 (mod loaded): $(wc -l < at1.txt) positions read"
cat at1.txt
cp -r world world-after-run1
python3 -I "$ROOT/scripts/dump-sections.py" world > sections1.txt || true

# ---- 2. the plain game ----
unset JAVA_TOOL_OPTIONS
start_server_vanilla m2.log
wait_for 'Done (' 240
echo "forceload add -16 -32 40 16" >&3
sleep 4
probe
wait_for 'PROBE-DONE' 60
echo "save-all flush" >&3
wait_for 'Saved the game' 60
stop_server
grep -E ' AT ' m2.log | sed 's/.*Server\] //' | sort -u > at2.txt
echo "run 2 (plain game):"; cat at2.txt
python3 -I "$ROOT/scripts/dump-sections.py" world > sections2.txt || true

# ---- 3. the plain game again ----
start_server_vanilla m3.log
wait_for 'Done (' 240
echo "forceload add -16 -32 40 16" >&3
sleep 4
probe
wait_for 'PROBE-DONE' 60
stop_server
grep -E ' AT ' m3.log | sed 's/.*Server\] //' | sort -u > at3.txt
diff at2.txt at3.txt && echo "run 3 == run 2"
trap - EXIT
echo "measurement done; logs m1.log m2.log m3.log in $DIR"
