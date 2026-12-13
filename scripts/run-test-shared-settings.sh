#!/usr/bin/env bash
# Real-client proof of shared vs personal config settings: a server whose config-demo mod declares volume
# (shared) and greeting (shared, needs restart) with its own values, and a client with different values.
#   JAVA_HOME=<jdk 25> ARBOR_PORT=... ARBOR_DISPLAY=... scripts/run-test-shared-settings.sh
# Joined, the client's mod sees the server's volume and the generated config screen says "set by server";
# the greeting is only listed as needing a restart; leaving puts the player's own values back; the player's
# config file is never changed.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f build/client-test-mods/config-demo.jar ] || ./gradlew -q jars clientTestMods
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-shared.XXXXXX")"
mkdir -p "$WORK/server/config" "$WORK/game/config"
printf 'volume=11\ngreeting=bonjour\nloud=true\n' > "$WORK/server/config/config-demo.properties"
printf 'volume=3\ngreeting=hello\nloud=false\n' > "$WORK/game/config/config-demo.properties"
cp "$WORK/game/config/config-demo.properties" "$WORK/own-before.properties"
export ARBOR_SERVER_DIR="$WORK/server" ARBOR_CLIENT_DIR="$WORK/game" ARBOR_KEEP=1 ARBOR_HELLO=0
export ARBOR_SERVER_MODS=build/client-test-mods/config-demo.jar ARBOR_CLIENT_MODS=build/client-test-mods/config-demo.jar
export ARBOR_SHOTS="${ARBOR_SHOTS:-$WORK/shots}" ARBOR_OWN_BEFORE="$WORK/own-before.properties"
export ARBOR_CLIENT_STEPS=scripts/client-steps-shared-settings.sh
scripts/run-test-client.sh
echo "screenshots: $ARBOR_SHOTS"
