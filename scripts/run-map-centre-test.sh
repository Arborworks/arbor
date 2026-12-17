#!/usr/bin/env bash
# Proves on a real 26.3 server that the ownership mark of a picture map (its saved centre, about 42 million blocks out)
# survives the game's own save and load, a restart and a kill -9, and that the world still loads WITHOUT Arbor.
# NOT YET RUN when it was written. Uses the example mod's /arbormap, /arbormapagain and /arbormapfind.
#
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> ARBOR_SERVER_DIR=<EMPTY folder holding the accepted eula.txt> \
#     [ARBOR_PORT=25593] scripts/run-map-centre-test.sh        (needs build/jars/arbor-agent.jar and hello-arbor.jar: ./gradlew jars)
#
# Run 1  make map A, redraw it, save-all; read data/minecraft/maps/A.dat and compare xCenter/zCenter/scale/locked with the mark.
# Run 2  restart: A is still found (the mark is read back); make B and save; make C and kill -9 the server at once.
# Run 3  after the crash: A and B are found, every maps/*.dat on disk has the expected centre (and a C that was saved
#        is found too); the id counter (data/minecraft/maps/last_id.dat) is compared with the highest map file and reported.
# Run 4  the plain game with no agent loads the world ("Done"), no map error in the log, then stops; the centres are
#        read again and must be unchanged.
# Loopback only, offline mode, the scripted client from scripts/join_bot.py. Servers and bots are stopped by their own PIDs.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
: "${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR to an empty test server folder}"
DIR="$ARBOR_SERVER_DIR"
PORT="${ARBOR_PORT:-25593}"
source scripts/test-server-lib.sh
[ -f build/jars/arbor-agent.jar ] && [ -f build/jars/hello-arbor.jar ] || { echo "run ./gradlew jars first" >&2; exit 1; }
arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
arbor_prepare_dir "$DIR" "$PORT" 1
rm -rf "$DIR/world" "$DIR/arbor-data"; rm -f "$DIR"/mods/*.jar
cp build/jars/hello-arbor.jar "$DIR/mods/"
sed -i "/^pause-when-empty-seconds=/d" "$DIR/server.properties"; echo "pause-when-empty-seconds=-1" >> "$DIR/server.properties"
export ARBOR_AGENT="$PWD/build/jars/arbor-agent.jar"
JOIN_BOT="$PWD/scripts/join_bot.py"
BOT_PID=""
stop_bot() { if [ -n "$BOT_PID" ]; then kill "$BOT_PID" 2>/dev/null || true; wait "$BOT_PID" 2>/dev/null || true; BOT_PID=""; fi; }
trap 'stop_bot; arbor_cleanup' EXIT
cd "$DIR"
start_bot() { # the bot stays long enough for the whole run
  python3 -I "$JOIN_BOT" "$PORT" ArborBot "$(bot_stay 150)" > bot.log 2>&1 &
  BOT_PID=$!
  wait_for 'ArborBot joined the game' 120
}

# Reads data/minecraft/maps/<id>.dat (gzip NBT) and prints "xCenter zCenter scale locked".
nbt() { python3 -I - "$1" <<'PY'
import gzip, struct, sys
b = gzip.open(sys.argv[1]).read(); p = 0
def u(f, n):
    global p
    v = struct.unpack(f, b[p:p+n])[0]; p += n; return v
def read_str():
    global p
    n = u(">H", 2); s = b[p:p+n].decode("utf-8", "replace"); p += n; return s
def payload(t):
    global p
    if t == 1: return u(">b", 1)
    if t == 2: return u(">h", 2)
    if t == 3: return u(">i", 4)
    if t == 4: return u(">q", 8)
    if t == 5: return u(">f", 4)
    if t == 6: return u(">d", 8)
    if t == 7:
        n = u(">i", 4); p += n; return "bytes"
    if t == 8: return read_str()
    if t == 9:
        it = u(">b", 1); n = u(">i", 4); return [payload(it) for _ in range(n)]
    if t == 10:
        d = {}
        while True:
            tt = u(">b", 1)
            if tt == 0: return d
            k = read_str(); d[k] = payload(tt)
    if t == 11:
        n = u(">i", 4); p += 4*n; return "ints"
    if t == 12:
        n = u(">i", 4); p += 8*n; return "longs"
    raise SystemExit("bad tag %d" % t)
t = u(">b", 1); read_str(); root = payload(t)
d = root.get("data", root)
print(d["xCenter"], d["zCenter"], d.get("scale", 0), d.get("locked", 0))
PY
}
# The mark the example mod's pictures must have: (300000 + low 15 bits of "hello-arbor".hashCode()) * 128, likewise the high half.
MARK=$(python3 -I - <<'PY'
h = 0
for ch in "hello-arbor": h = (31 * h + ord(ch)) & 0xFFFFFFFF
print((300000 + (h & 0x7FFF)) * 128, (300000 + ((h >> 15) & 0x7FFF)) * 128, 0, 1)
PY
)
echo "expected mark (xCenter zCenter scale locked): $MARK"
check_file() { # id
  local got; got=$(nbt "world/data/minecraft/maps/$1.dat")
  [ "$got" = "$MARK" ] || { echo "FAIL: maps/$1.dat has '$got', expected '$MARK'" >&2; exit 1; }
  echo "ok: maps/$1.dat centre/scale/locked = $got"
}
check_all() { local f id n=0; for f in world/data/minecraft/maps/[0-9]*.dat; do [ -e "$f" ] || continue; n=$((n+1)); id=${f##*/}; check_file "${id%.dat}"; done; [ "$n" -gt 0 ] || { echo "FAIL: no map_*.dat under world/data/minecraft (wrong path, or nothing was saved)" >&2; exit 1; }; }
new_map() { # prints the id; needs ArborBot online
  local before; before=$(grep -c 'map made: id [0-9]* given true found true' "$LOG" || true)
  echo "arbormap ArborBot" >&3
  local i; for i in $(seq 1 90); do   # wait for a NEW line: an earlier map's line must not be taken for this one
    [ "$(grep -c 'map made: id [0-9]* given true found true' "$LOG" || true)" -gt "$before" ] && break
    kill -0 "$PID" 2>/dev/null || { echo "server exited early" >&2; exit 1; }
    sleep 1
  done
  [ "$(grep -c 'map made: id [0-9]* given true found true' "$LOG" || true)" -gt "$before" ] || { echo "FAIL: no new map was made" >&2; exit 1; }
  grep -o 'map made: id [0-9]*' "$LOG" | tail -1 | grep -o '[0-9]*$'
}
found() { # id expected(true|false)
  echo "arbormapfind $1" >&3
  wait_for "map find: id $1 found $2" 60
}

echo "---- run 1: make A, redraw, save, read the saved centre"
start_server c1.log; wait_for 'Done (' 240
start_bot
A=$(new_map)
echo "arbormapagain" >&3; wait_for "map redrawn: id $A" 60
echo "save-all flush" >&3; wait_for 'Saved the game' 60
check_file "$A"
stop_bot; stop_server

echo "---- run 2: restart (A found), make B and save, make C and kill -9 at once"
start_server c2.log; wait_for 'Done (' 240
start_bot
found "$A" true
check_file "$A"
B=$(new_map)
echo "save-all flush" >&3; wait_for 'Saved the game' 60
check_file "$B"
C=$(new_map)
kill -9 "$PID"; wait "$PID" 2>/dev/null || true; exec 3>&-; rm -f console.in; PID=""
stop_bot
echo "killed with -9 right after making C=$C (saved or not: reported below)"

echo "---- run 3: after the crash"
check_all
start_server c3.log; wait_for 'Done (' 240
start_bot
found "$A" true
found "$B" true
if [ -f "world/data/minecraft/maps/$C.dat" ]; then found "$C" true; echo "note: C survived the kill"; else found "$C" false; echo "note: C was lost with the kill (not saved yet): expected"; fi
python3 -I - <<'PY'
import glob, gzip, re
ids = sorted(int(re.search(r"maps/(\d+)\.dat", f).group(1)) for f in glob.glob("world/data/minecraft/maps/[0-9]*.dat"))
print("map files:", ids)
assert ids, "no map files found under world/data/minecraft"
try:
    import struct
    raw = gzip.open("world/data/minecraft/maps/last_id.dat").read()
    i = raw.find(b"map")
    # the counter is an int right after the key name "map" (tag type 3)
    n = struct.unpack(">i", raw[i+3:i+7])[0] if i >= 0 else None
    print("idcounts map counter:", n, "(the next free id is counter + 1; a counter below the highest file is the reuse hazard)")
    if ids and n is not None and n < ids[-1]:
        print("WARNING: counter", n, "is below the highest map file", ids[-1], ": an id can be handed out again")
except Exception as e:
    print("idcounts not read:", e)
PY
stop_bot; stop_server

echo "---- run 4: the plain game with no Arbor loads the same world"
cp -r world world-before-vanilla
start_server_vanilla c4.log; wait_for 'Done (' 240
echo "save-all flush" >&3; wait_for 'Saved the game' 60
if grep -iE 'map_[0-9]+|MapItemSavedData|Failed to read|Couldn.t load|Exception' c4.log | grep -iv 'Saved the game'; then
  echo "FAIL: the plain game logged a problem with the world (lines above)" >&2; exit 1
fi
stop_server "Stopping server"
check_all
ls world-before-vanilla/data/minecraft/maps/[0-9]*.dat >/dev/null 2>&1 || { echo "FAIL: no saved maps in world-before-vanilla" >&2; exit 1; }
for f in world-before-vanilla/data/minecraft/maps/[0-9]*.dat; do
  cmp -s "$f" "world/data/minecraft/maps/${f##*/}" && echo "ok: ${f##*/} byte-identical after the plain game" || echo "note: ${f##*/} was rewritten by the plain game (centre rechecked above)"
done
rm -rf world-before-vanilla
trap - EXIT
echo "proof: picture-map centre kept by save, restart, kill -9 and a plain-game load; map ids $A $B $C"
