#!/usr/bin/env bash
# The one-command check: build + smoke test + TransformCheck (server and client) + a real 26.3
# server on a fresh flat world with the join bot. Exits non-zero on the first missing proof line.
# Cleans up its own server (by PID) and its world every time.
#
#   JAVA_HOME=<jdk 25> ./check.sh
#
# Game files (read only, never in this repo). Either point MC_LATHE_DL at a download folder laid
# out like this, or set each variable yourself:
#   MC_SERVER_JAR        $MC_LATHE_DL/jar/server.jar                (official bundler jar)
#   MC_SERVER_INNER_JAR  $MC_LATHE_DL/inner/META-INF/versions/26.3/server-26.3.jar
#   MC_SERVER_LIBS       every jar under $MC_LATHE_DL/brig          (verifier lookups only)
#   MC_CLIENT_JAR        $MC_LATHE_DL/client/client.jar             (optional)
#   MC_CLIENT_LIBS       $MC_LATHE_DL/client/libs/*.jar             (optional)
# EULA: the server only starts if eula=true is in $MC_LATHE_EULA_FILE (the owner's accepted file,
# default /root/scratch/mc-lathe-server/eula.txt) or MC_LATHE_ACCEPT_EULA=true is set.
# MC_LATHE_SKIP_SERVER=1 stops after the offline checks.
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
DL="${MC_LATHE_DL:-/root/scratch/mc-lathe-dl}"
VERSION="${MC_LATHE_GAME_VERSION:-26.3}"
export MC_SERVER_JAR="${MC_SERVER_JAR:-$DL/jar/server.jar}"
export MC_SERVER_INNER_JAR="${MC_SERVER_INNER_JAR:-$DL/inner/META-INF/versions/$VERSION/server-$VERSION.jar}"
if [ -z "${MC_SERVER_LIBS:-}" ] && [ -d "$DL/brig" ]; then
  MC_SERVER_LIBS="$(find "$DL/brig" -name '*.jar' | sort | tr '\n' ' ')"
fi
export MC_SERVER_LIBS="${MC_SERVER_LIBS:-}"
if [ -z "${MC_CLIENT_JAR:-}" ] && [ -f "$DL/client/client.jar" ]; then
  export MC_CLIENT_JAR="$DL/client/client.jar"
  export MC_CLIENT_LIBS="${MC_CLIENT_LIBS:-$(ls "$DL"/client/libs/*.jar 2>/dev/null | tr '\n' ' ')}"
fi

step() { printf '\n== %s\n' "$*"; }

step "build, smoke test, TransformCheck"
[ -f "$MC_SERVER_INNER_JAR" ] || { echo "no server inner jar at $MC_SERVER_INNER_JAR" >&2; exit 1; }
./gradlew --console=plain -q check

if [ "${MC_LATHE_SKIP_SERVER:-}" = 1 ]; then
  step "real server skipped (MC_LATHE_SKIP_SERVER=1)"
  exit 0
fi

step "real $VERSION server with the join bot (fresh world)"
[ -f "$MC_SERVER_JAR" ] || { echo "no server jar at $MC_SERVER_JAR" >&2; exit 1; }
WORK="$(mktemp -d "${TMPDIR:-/tmp}/mc-lathe-check.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
EULA_FILE="${MC_LATHE_EULA_FILE:-/root/scratch/mc-lathe-server/eula.txt}"
if grep -qs '^eula=true' "$EULA_FILE"; then cp "$EULA_FILE" "$WORK/eula.txt"; fi
MC_LATHE_SERVER_DIR="$WORK" MC_LATHE_JOIN_BOT=1 scripts/run-test-server.sh

step "check.sh: PASS"
