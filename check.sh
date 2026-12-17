#!/usr/bin/env bash
# The one-command check: build + smoke test + TransformCheck (server and client) + a real 26.3
# server on a fresh flat world with the join bot. Exits non-zero on the first missing proof line.
# Cleans up its own server (by PID) and its world every time.
#
#   JAVA_HOME=<jdk 25> ./check.sh
#
# Game files (read only, never in this repo). Either point ARBOR_DL at a download folder laid
# out like this, or set each variable yourself:
#   MC_SERVER_JAR        $ARBOR_DL/jar/server.jar                (official bundler jar)
#   MC_SERVER_INNER_JAR  $ARBOR_DL/inner/META-INF/versions/26.3/server-26.3.jar
#   MC_SERVER_LIBS       every jar under $ARBOR_DL/brig          (verifier lookups only)
#   MC_CLIENT_JAR        $ARBOR_DL/client/client.jar             (optional)
#   MC_CLIENT_LIBS       $ARBOR_DL/client/libs/*.jar             (optional)
# EULA: the server only starts if eula=true is in $ARBOR_EULA_FILE (a file you accepted,
# default /root/scratch/arbor-server/eula.txt) or ARBOR_ACCEPT_EULA=true is set.
# ARBOR_SKIP_SERVER=1 stops after the offline checks. Then the REAL client (scripts/run-test-client.sh,
# Xvfb + software OpenGL, offline user ArborDev) runs if its natives and assets were fetched
# (scripts/fetch-client-files.py); ARBOR_SKIP_CLIENT=1 skips it.
# Ports: unless ARBOR_PORT (game server) / ARBOR_PACK_PORT (resource-pack server) are set, this picks free ones
# itself, so two checks can run on one machine. Every real-server step below reuses them one after another.
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
DL="${ARBOR_DL:-/root/scratch/arbor-dl}"
export ARBOR_DL="$DL"
VERSION="${ARBOR_GAME_VERSION:-26.3}"
export MC_SERVER_JAR="${MC_SERVER_JAR:-$DL/jar/server.jar}"
export MC_SERVER_INNER_JAR="${MC_SERVER_INNER_JAR:-$DL/inner/META-INF/versions/$VERSION/server-$VERSION.jar}"
if [ -z "${MC_SERVER_LIBS:-}" ] && [ -d "$DL/brig" ]; then
  MC_SERVER_LIBS="$(find "$DL/brig" -name '*.jar' | sort | tr '\n' ' ')"
fi
# fastutil (LivingEntity's frames mention its maps; the bundler jar carries it, the client libs have a copy)
MC_SERVER_LIBS="${MC_SERVER_LIBS:-} $(ls "$DL"/client/libs/fastutil-*.jar 2>/dev/null | tr '\n' ' ')"
# gson and DataFixerUpper (PlayerAdvancements frames mention JsonIOException, DynamicOps; the ItemStack codec hooks mention App; same copies from the client libs)
MC_SERVER_LIBS="${MC_SERVER_LIBS:-} $(ls "$DL"/client/libs/{gson,datafixerupper}-*.jar 2>/dev/null | tr '\n' ' ')"
export MC_SERVER_LIBS="${MC_SERVER_LIBS:-}"
if [ -z "${MC_CLIENT_JAR:-}" ] && [ -f "$DL/client/client.jar" ]; then
  export MC_CLIENT_JAR="$DL/client/client.jar"
  export MC_CLIENT_LIBS="${MC_CLIENT_LIBS:-$(ls "$DL"/client/libs/*.jar 2>/dev/null | tr '\n' ' ')}"
fi

step() { printf '\n== %s\n' "$*"; }

# The agent's own version (Versions.ARBOR, what requires-arbor is checked against) must match the build's.
GRADLE_VERSION=$(sed -n 's/^ *version = "\([^"]*\)".*/\1/p' build.gradle.kts | head -1)
AGENT_VERSION=$(sed -n 's/.*String ARBOR = "\([^"]*\)".*/\1/p' agent/src/dev/danielstephenson/arbor/agent/Versions.java)
[ "${GRADLE_VERSION%-SNAPSHOT}" = "$AGENT_VERSION" ] \
  || { echo "version mismatch: build.gradle.kts $GRADLE_VERSION, Versions.ARBOR $AGENT_VERSION" >&2; exit 1; }
step "build, smoke test, TransformCheck"
[ -f "$MC_SERVER_INNER_JAR" ] || { echo "no server inner jar at $MC_SERVER_INNER_JAR" >&2; exit 1; }
./gradlew --console=plain -q check

step "release tooling and mod-author docs: release notes, doc snippets, the standalone mod build (api jar from build/release)"
python3 -I scripts/test_release_notes.py
python3 -I scripts/test_join_bot.py
python3 -I scripts/check-doc-snippets.py --self-test
python3 -I scripts/check-doc-snippets.py
scripts/test-free-display.sh
scripts/test-failure-report.sh
scripts/test-after-join-line.sh
./gradlew --console=plain -q releaseAssets
(cd build/release && sha256sum -c SHA256SUMS)
scripts/test-standalone-build.sh

if [ "${ARBOR_SKIP_SERVER:-}" = 1 ]; then
  step "real server skipped (ARBOR_SKIP_SERVER=1)"
  exit 0
fi

# Ask the OS for two free loopback ports (bind port 0); both sockets are open together so they differ.
if [ -z "${ARBOR_PORT:-}" ] || [ -z "${ARBOR_PACK_PORT:-}" ]; then
  FREE_PORTS="$(python3 -I -c 'import socket
a = socket.socket(); b = socket.socket()
a.bind(("127.0.0.1", 0)); b.bind(("127.0.0.1", 0))
print(a.getsockname()[1], b.getsockname()[1])')"
  export ARBOR_PORT="${ARBOR_PORT:-${FREE_PORTS% *}}"
  export ARBOR_PACK_PORT="${ARBOR_PACK_PORT:-${FREE_PORTS#* }}"
fi
echo "check.sh: game port $ARBOR_PORT, resource-pack port $ARBOR_PACK_PORT"

step "real $VERSION server with the join bot (fresh world)"
[ -f "$MC_SERVER_JAR" ] || { echo "no server jar at $MC_SERVER_JAR" >&2; exit 1; }
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-check.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
EULA_FILE="${ARBOR_EULA_FILE:-/root/scratch/arbor-server/eula.txt}"
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$WORK/eula.txt"; fi
ARBOR_SERVER_DIR="$WORK" ARBOR_JOIN_BOT=1 ARBOR_TEST_MODS=1 scripts/run-test-server.sh

step "pets AI pack (entity events, per-entity data, pathfinding, owner and sitting) on a real server, then the plain game"
AI="$(mktemp -d "${TMPDIR:-/tmp}/arbor-petsai.XXXXXX")"
trap 'rm -rf "$WORK" "$AI"' EXIT
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$AI/eula.txt"; fi
ARBOR_SERVER_DIR="$AI" scripts/run-pets-ai-test.sh

step "distribution zip: unit tests of the launcher argument, then the zip's own start script on the real server"
python3 -I dist/test_launcher_args.py
scripts/run-dist-server.sh

step "registered items (design A1): real server, lossless stand-in saving, plain-game removal, re-add, login-phase gate"
REG="$(mktemp -d "${TMPDIR:-/tmp}/arbor-registry.XXXXXX")"
trap 'rm -rf "$WORK" "$AI" "$REG"' EXIT
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$REG/eula.txt"; fi
ARBOR_SERVER_DIR="$REG" scripts/run-test-registry.sh

step "sidebar objective after a crash (SIGKILL): removed at the next start, clean world for the plain game"
SBC="$(mktemp -d "${TMPDIR:-/tmp}/arbor-sidebar.XXXXXX")"
trap 'rm -rf "$WORK" "$AI" "$REG" "$SBC"' EXIT
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$SBC/eula.txt"; fi
ARBOR_SERVER_DIR="$SBC" scripts/run-test-sidebar-crash.sh

step "WebAssembly host (polyglot P1): AssemblyScript demo answers a command and cancels TNT in its protected box"
WASM="$(mktemp -d "${TMPDIR:-/tmp}/arbor-wasm.XXXXXX")"
trap 'rm -rf "$WORK" "$AI" "$REG" "$SBC" "$WASM"' EXIT
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$WASM/eula.txt"; fi
ARBOR_SERVER_DIR="$WASM" scripts/run-test-wasm.sh
step "world API proofs (setBlockState, blockState, isLoaded, containers, item entities, velocity) on a real server"
WAPI="$(mktemp -d "${TMPDIR:-/tmp}/arbor-worldapi.XXXXXX")"
trap 'rm -rf "$WORK" "$AI" "$REG" "$SBC" "$WASM" "$WAPI"' EXIT
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$WAPI/eula.txt"; fi
ARBOR_SERVER_DIR="$WAPI" scripts/run-test-world-api.sh
if command -v npm >/dev/null 2>&1; then
  step "AssemblyScript demo rebuilds to the checked-in wasm (npm present)"
  ASB="$(mktemp -d "${TMPDIR:-/tmp}/arbor-asb.XXXXXX")"
  cp -r examples/wasm-assemblyscript/. "$ASB/"
  rm -rf "$ASB/node_modules"
  (cd "$ASB" && npm ci --silent && npm run build --silent)
  cmp "$ASB/wasm-demo.wasm" examples/wasm-assemblyscript/wasm-demo.wasm || { echo "checked-in wasm-demo.wasm is stale: cd examples/wasm-assemblyscript && npm run build" >&2; exit 1; }
  rm -rf "$ASB"
fi

if [ "${ARBOR_SKIP_CLIENT:-}" != 1 ] && ls "$DL"/client/libs/*natives-linux*.jar >/dev/null 2>&1 && [ -d "$DL/assets/indexes" ]; then
  step "real $VERSION client on a virtual display, joined to a fresh test server"
  # Keys, chat, action bar, mod screens, rebinding, Mods screen, HUD anchors, join/leave, driven with xdotool (ARBOR_CLIENT_STEPS= to skip).
  ARBOR_CLIENT_STEPS="${ARBOR_CLIENT_STEPS-scripts/client-steps-all.sh}" scripts/run-test-client.sh
  step "real $VERSION client with a really registered item (hello-registry on both sides)"
  ARBOR_SERVER_MODS=build/jars/hello-registry.jar ARBOR_CLIENT_MODS=build/jars/hello-registry.jar \
    ARBOR_CLIENT_STEPS=scripts/client-steps-registry.sh scripts/run-test-client.sh
  step "real client whose mod set differs from the server's: the handshake names missing / different / extra, policy require removes it"
  mkdir -p build/modsync-check
  cp build/jars/hello-arbor-client.jar build/modsync-check/hello-arbor-client.jar
  python3 -I -c 'import zipfile; z = zipfile.ZipFile("build/modsync-check/hello-arbor-client.jar", "a"); z.writestr("rebuilt.txt", "same version, other file"); z.close()'
  ARBOR_MODSYNC_HTTP_PORT="${ARBOR_MODSYNC_HTTP_PORT:-25595}" ARBOR_MODSYNC_POLICY=require ARBOR_SERVER_CLIENT_MODS="build/jars/hello-arbor-client.jar build/client-test-mods/config-demo.jar" \
    ARBOR_CLIENT_MODS="build/modsync-check/hello-arbor-client.jar build/test-mods/svc-provider.jar" \
    MODSYNC_EXPECT='missing config-demo; different hello-arbor-client; extra svc-provider' \
    ARBOR_CLIENT_STEPS=scripts/client-steps-modsync.sh scripts/run-test-client.sh
  step "real client: a staged mod set is applied at launch (and confirmed), and one that never starts is rolled back"
  scripts/run-test-apply.sh confirm
  scripts/run-test-apply.sh abandon
  step "real client end to end: join a server with a different mod set, accept the one-click fix, relaunch, now the same mods"
  scripts/test-modsync-fix.sh
  step "the same, with the server's set from a pack file, from a published feed, and the fix accepted from the title screen"
  scripts/test-modsync-fix.sh pack
  scripts/test-modsync-fix.sh feed
  scripts/test-modsync-fix.sh title
  if [ -z "${ARBOR_CLIENT_STEPS+x}" ]; then
    step "real client again with 11 extra client mods: the Mods screen scrolls, a generated config screen saves"
    ARBOR_CLIENT_MODS="build/client-test-mods/config-demo.jar build/client-test-mods/filler-mods.jar" \
      ARBOR_CLIENT_STEPS=scripts/client-steps-mods-scroll.sh scripts/run-test-client.sh
  fi
  step "real client and server with shared config settings (config-demo on both sides, different values)"
  scripts/run-test-shared-settings.sh
else
  step "real client skipped (ARBOR_SKIP_CLIENT=1, or no natives/assets: python3 -I scripts/fetch-client-files.py)"
fi

step "check.sh: PASS"
