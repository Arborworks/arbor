#!/usr/bin/env bash
# Server-side proof of the WebAssembly host (docs/design/polyglot.md, docs/polyglot.md) on the real 26.3 server:
# wasm-host.jar plus the checked-in AssemblyScript demo (examples/wasm-assemblyscript/wasm-demo.wasm) in mods/.
#   1. /wasmhello, run by a bot, is answered by the wasm module (reply text reaches the client)
#   2. TNT inside the demo's protected box (x/z 400..415) is cancelled by the wasm module; the planks survive
#   3. TNT outside the box next to it: the blast destroys the unprotected planks but the module removes the
#      protected block from the blast list ("spared N protected block(s)"), so that one survives
# Usage: JAVA_HOME=<jdk 25> ARBOR_PORT=<port> ARBOR_SERVER_DIR=<empty folder with eula.txt> scripts/run-test-wasm.sh
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
DIR="${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR}"
PORT="${ARBOR_PORT:-25591}"
source scripts/test-server-lib.sh
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
[ -f build/jars/wasm-host.jar ] || ./gradlew -q jars
arbor_prepare_dir "$DIR" "$PORT" 1
rm -f "$DIR"/mods/*.jar "$DIR"/mods/*.wasm
cp build/jars/wasm-host.jar "$DIR/mods/"
cp examples/wasm-assemblyscript/wasm-demo.wasm "$DIR/mods/"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
BOT="$PWD/scripts/join_bot.py"
cd "$DIR"
trap 'arbor_cleanup' EXIT

start_server console1.log
wait_for 'loaded wasm mod wasm-demo' 120
wait_for 'wasm \[?wasm-demo\]? assemblyscript demo loaded\|assemblyscript demo loaded' 10
wait_for 'Done (' 120

echo "forceload add 396 396 428 428" >&3
wait_for 'orceload\|force loaded\|Marked' 30
python3 -I "$BOT" "$PORT" ArborBot 25 --run='wasmhello' > bot1.log 2>&1 &
BOT_PID=$!
wait_for 'ArborBot joined the game' 30
echo "gamemode creative ArborBot" >&3
echo "tp ArborBot 407 -50 380" >&3
# planks: one inside the box (407), then TNT right on it; control planks outside at 424
echo "setblock 407 -60 407 minecraft:oak_planks" >&3
echo "summon minecraft:tnt 407 -60 407 {fuse:1}" >&3
wait_for 'cancelled explosion at 407, 407 (protected box)' 30
echo 'execute if block 407 -60 407 minecraft:oak_planks run say CHK-INSIDE-SURVIVED' >&3
wait_for '\[Server\] CHK-INSIDE-SURVIVED' 30

# edge blast centred outside the box (x=418) with planks on both sides of the box edge
echo "setblock 414 -60 407 minecraft:oak_planks" >&3
echo "setblock 419 -60 407 minecraft:oak_planks" >&3
echo "summon minecraft:tnt 418 -60 407 {fuse:1}" >&3
wait_for 'explosion at 418, 407 spared [0-9]* protected block' 30
echo 'execute if block 414 -60 407 minecraft:oak_planks run say CHK-PROTECTED-SURVIVED' >&3
echo 'execute unless block 419 -60 407 minecraft:oak_planks run say CHK-CONTROL-DESTROYED' >&3
wait_for '\[Server\] CHK-PROTECTED-SURVIVED' 30
wait_for '\[Server\] CHK-CONTROL-DESTROYED' 30
wait "$BOT_PID" || true
expect 'got reply: .*Hello from WebAssembly \(AssemblyScript\), ArborBot' bot1.log "wasm command reply reached the bot"
stop_server
echo "wasm host: PASS (command answered, explosion cancelled, protected block spared)"
