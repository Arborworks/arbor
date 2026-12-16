#!/usr/bin/env bash
# Server-side proof of the world-mutating server APIs on the real 26.3 server, in Arbor's own check
# (they were proven only in the conveyors repo before): hello-arbor's /arborworldapi (example-mod/.../WorldApiProof.java)
# logs one "WORLDAPI PASS|FAIL name" line per assertion, then "WORLDAPI DONE pass=N fail=M".
#   setBlockState (onlyIfReplaceable true/false), blockState, isLoaded, isContainer, takeItem, insertItem,
#   entitiesInBox, EntityHandle velocity/setVelocity/onGround/ageTicks/itemStack/extendItemLifetime/remove, ItemHandle.drop
# The script adds what the mod cannot see: vanilla `execute if block` agrees with the API read-back, and a vanilla
# `forceload query` shows the far chunk was never loaded by the API calls. No bot.
# Usage: JAVA_HOME=<jdk 25> ARBOR_PORT=<port> ARBOR_SERVER_DIR=<empty folder with eula.txt> scripts/run-test-world-api.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR}"
PORT="${ARBOR_PORT:-25592}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/hello-arbor.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 0
rm -rf "$DIR/world" "$DIR/arbor-data"
rm -f "$DIR"/mods/*.jar
cp build/jars/hello-arbor.jar "$DIR/mods/"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
cd "$DIR"
trap 'arbor_cleanup' EXIT

start_server console1.log
wait_for 'Done (' 180
echo "forceload add 590 590 640 610" >&3
wait_for 'orceload\|force loaded\|Marked' 60
# a tick or two for the chunks to finish loading
echo "say CHK-READY" >&3
wait_for '\[Server\] CHK-READY' 30
echo "arborworldapi" >&3
wait_for 'WORLDAPI DONE' 120
# vanilla agrees with the API read-back (the stone from setBlockState onlyIfReplaceable=false)
echo 'execute if block 600 -60 600 minecraft:stone run say CHK-STONE' >&3
echo 'execute if block 602 -60 600 minecraft:oak_stairs[facing=east,half=top] run say CHK-STAIRS' >&3
echo 'execute if block 610 -60 600 minecraft:chest run say CHK-CHEST' >&3
echo 'execute unless block 604 -50 600 minecraft:crimson_button run say CHK-NOBUTTON' >&3
echo 'forceload query 1000000 1000000' >&3
wait_for '\[Server\] CHK-STONE' 30
wait_for '\[Server\] CHK-STAIRS' 30
wait_for '\[Server\] CHK-CHEST' 30
wait_for '\[Server\] CHK-NOBUTTON' 30
wait_for 'is not marked to be force loaded\|not marked' 30
if grep -q 'WORLDAPI FAIL' console1.log; then
  grep 'WORLDAPI FAIL' console1.log >&2; echo "world api: FAIL" >&2; exit 1
fi
grep -E 'WORLDAPI DONE pass=[0-9]+ fail=0' console1.log >/dev/null || { echo "world api: bad DONE line" >&2; exit 1; }
grep 'WORLDAPI' console1.log
stop_server
echo "world api: PASS ($(grep -o 'WORLDAPI DONE pass=[0-9]*' console1.log | head -1))"
