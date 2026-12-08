#!/usr/bin/env bash
# Builds mc-lathe with plain javac/jar (no build tool yet). Output in build/.
#   JAVA_HOME=/path/to/jdk-25 ./build.sh        full build (agent can hook the game)
#   ./build.sh  with JDK 21-24                   everything except the hook transformer; the
#                                                agent then refuses to start (26.x needs 25 anyway)
# Optional offline checks against real game jars (read only; JDK 25):
#   MC_SERVER_INNER_JAR=<META-INF/versions/26.3/server-26.3.jar extracted from server.jar>
#   MC_CLIENT_JAR=<official 26.3 client.jar>
set -euo pipefail
cd "$(dirname "$0")"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
FEATURE=$("$JAVA" -XshowSettings:properties -version 2>&1 | sed -n 's/.*java.specification.version = //p')
B=build
rm -rf "$B" && mkdir -p "$B"/{classes,jars}

compile() { # out-dir release classpath src-dir...
  local out=$1 rel=$2 cp=$3; shift 3
  mkdir -p "$out"
  "$JAVAC" --release "$rel" -Xlint:all -Werror -d "$out" ${cp:+-cp "$cp"} $(find "$@" -name '*.java')
}

C=$B/classes
compile $C/bridge 21 "" bridge/src
compile $C/api 21 "" api/src
compile $C/agent 21 "$C/bridge:$C/api" agent/src
if [ "$FEATURE" -ge 25 ]; then
  compile $C/agent 25 "$C/bridge:$C/api:$C/agent" agent/src25
else
  echo "build: JDK $FEATURE < 25, skipping HookTransformer (agent will not start)" >&2
fi
compile $C/example 21 "$C/api" example-mod/src
cp -r example-mod/resources/. $C/example/
compile $C/example-client 21 "$C/api" example-client-mod/src
cp -r example-client-mod/resources/. $C/example-client/

"$JAR" --create --file $B/jars/mc-lathe-bridge.jar -C $C/bridge .
printf 'Premain-Class: dev.danielstephenson.mclathe.agent.LatheAgent\nBoot-Class-Path: mc-lathe-bridge.jar\n' > $B/agent.mf
"$JAR" --create --file $B/jars/mc-lathe-agent.jar --manifest $B/agent.mf -C $C/agent . -C $C/api .
"$JAR" --create --file $B/jars/hello-lathe.jar -C $C/example .
"$JAR" --create --file $B/jars/hello-lathe-client.jar -C $C/example-client .

# Smoke test: real loader + real example mod jars, events fired through the bridge.
compile $C/test 21 "$C/bridge:$C/api:$C/agent" test/src
mkdir -p $B/smoke/mods $B/smoke/config
cp $B/jars/hello-lathe.jar $B/jars/hello-lathe-client.jar $B/smoke/mods/
printf 'greeting=Hi there\nprotect-at-or-below-y=-62\n' > $B/smoke/config/hello-lathe.properties
"$JAVA" -cp "$C/test:$C/agent:$C/api:$C/bridge" dev.danielstephenson.mclathe.agent.DispatchSmokeTest $B/smoke

# Transform check: the real HookTransformer on the real game classes, plus the JDK verifier.
if [ "$FEATURE" -ge 25 ]; then
  compile $C/test 25 "$C/bridge:$C/api:$C/agent:$C/test" test/src25
  TC="$JAVA -cp $C/test:$C/agent:$C/api:$C/bridge dev.danielstephenson.mclathe.agent.TransformCheck"
  if [ -n "${MC_SERVER_INNER_JAR:-}" ]; then $TC server "$MC_SERVER_INNER_JAR" ${MC_SERVER_LIBS:-}; fi
  if [ -n "${MC_CLIENT_JAR:-}" ]; then $TC client "$MC_CLIENT_JAR" ${MC_CLIENT_LIBS:-}; fi
fi
ls -l $B/jars
