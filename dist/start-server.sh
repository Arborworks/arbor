#!/usr/bin/env bash
# Starts the official Minecraft server with the Arbor agent. Put this script, arbor-agent.jar and
# arbor-bridge.jar in your server folder next to server.jar (the official one from minecraft.net).
#
#   ./start-server.sh            (extra arguments go to the game, e.g. --port 25565)
#
# Environment: JAVA_HOME (a Java 25), ARBOR_MEMORY (default 2G), MC_SERVER_JAR (default ./server.jar),
# ARBOR_MODS_DIR (default ./mods). The Minecraft EULA is yours to read and accept: the game writes
# eula.txt on first start and stops; open it, read https://aka.ms/MinecraftEULA, and set eula=true
# yourself. This script never does that for you. Stop the server with `stop` in its console.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DIR"

JAVA=java
[ -z "${JAVA_HOME:-}" ] || JAVA="$JAVA_HOME/bin/java"
if ! command -v "$JAVA" >/dev/null 2>&1; then
  echo "Java was not found. Minecraft 26.x needs Java 25: install it (for example from https://adoptium.net)" >&2
  echo "or set JAVA_HOME to it, then run this script again." >&2
  exit 1
fi
VER_LINE="$("$JAVA" -version 2>&1 | head -n 1)"
VER="$(printf '%s\n' "$VER_LINE" | sed -n 's/.*version "\([0-9]*\)\(\.\([0-9]*\)\)\?.*/\1 \3/p')"
MAJOR="${VER%% *}"
[ "$MAJOR" != 1 ] || MAJOR="${VER##* }"          # old style "1.8.0": the second number
case "$MAJOR" in ''|*[!0-9]*) echo "Could not read the Java version from: $VER_LINE" >&2; exit 1;; esac
if [ "$MAJOR" -lt 25 ]; then
  echo "This is Java $MAJOR ($VER_LINE). Arbor and Minecraft 26.x need Java 25 or newer." >&2
  echo "Install Java 25 (https://adoptium.net) or point JAVA_HOME at it, then run this script again." >&2
  exit 1
fi

SERVER_JAR="${MC_SERVER_JAR:-$DIR/server.jar}"
MODS="${ARBOR_MODS_DIR:-$DIR/mods}"
for f in "$DIR/arbor-agent.jar" "$DIR/arbor-bridge.jar"; do
  [ -f "$f" ] || { echo "missing $f: keep arbor-agent.jar and arbor-bridge.jar next to this script" >&2; exit 1; }
done
[ -f "$SERVER_JAR" ] || {
  echo "No server.jar at $SERVER_JAR. Download the Minecraft 26.3 server jar from minecraft.net and put it" >&2
  echo "next to this script (Arbor never ships or downloads game files)." >&2
  exit 1
}
mkdir -p "$MODS"
if ! grep -qs '^eula=true' "$DIR/eula.txt"; then
  echo "Note: eula.txt does not say eula=true yet. The first start will stop with a message;" >&2
  echo "read https://aka.ms/MinecraftEULA, edit eula.txt yourself, then start again." >&2
fi

# exec: the server replaces this shell, so Ctrl+C and kill reach Java directly.
exec "$JAVA" "-Xmx${ARBOR_MEMORY:-2G}" "-javaagent:$DIR/arbor-agent.jar=$MODS" -jar "$SERVER_JAR" nogui "$@"
