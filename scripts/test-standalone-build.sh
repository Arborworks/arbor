#!/usr/bin/env bash
# Proves the standalone mod build of docs/getting-started.md (examples/getting-started/standalone): in a
# temporary folder (the wrapper, the tutorial sources and the standalone build files, nothing else) the
# build downloads the api jar from a file:// URL, checks its pinned sha256, and compiles the tutorial mod.
# A wrong sha256 and the placeholder must both fail. Needs build/release (./gradlew releaseAssets).
#
#   JAVA_HOME=<jdk 25> scripts/test-standalone-build.sh
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
API="$(ls "$ROOT"/build/release/arbor-api-*.jar | head -1)"
[ -f "$API" ] || { echo "no build/release/arbor-api-*.jar: run ./gradlew releaseAssets first" >&2; exit 1; }
SHA="$(sha256sum "$API" | cut -d' ' -f1)"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/arbor-standalone.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
SRC=examples/getting-started
cp -r "$SRC/src" "$SRC/resources" "$WORK/"
cp "$SRC"/standalone/*.kts "$WORK/"
cp -r gradlew gradle "$WORK/"
cd "$WORK"
GRADLE=(./gradlew --console=plain -q -Parbor.apiUrl="file://$API")
"${GRADLE[@]}" -Parbor.apiSha256="$SHA" jar
[ -f build/libs/greeter.jar ] || { echo "standalone build made no greeter.jar" >&2; exit 1; }
unzip -p build/libs/greeter.jar arbor-mod.properties | grep -q '^id=greeter$'
if "${GRADLE[@]}" -Parbor.apiSha256="$(printf '%064d' 0)" clean jar >/dev/null 2>&1; then
  echo "a wrong sha256 was accepted" >&2; exit 1
fi
# the example pins a real release hash; a build whose pin is still the placeholder must be refused
sed -i 's/^val arborApiSha256 = ".*"/val arborApiSha256 = "REPLACE_WITH_SHA256_FROM_SHA256SUMS"/' build.gradle.kts
grep -q 'REPLACE_WITH_SHA256_FROM_SHA256SUMS' build.gradle.kts || { echo "could not put the placeholder back" >&2; exit 1; }
if "${GRADLE[@]}" clean jar >/dev/null 2>&1; then
  echo "the sha256 placeholder was accepted" >&2; exit 1
fi
echo "standalone build: OK (greeter.jar compiled against the release api jar, wrong and placeholder sha256 rejected)"
