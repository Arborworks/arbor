#!/usr/bin/env bash
# Run by the release workflow (and by hand before tagging): the tag must equal the version in
# build.gradle.kts and in Versions.ARBOR, and must not be a -SNAPSHOT.
#
#   scripts/check-release-version.sh v0.3.0
set -euo pipefail
cd "$(dirname "$0")/.."
TAG="${1:?usage: check-release-version.sh vX.Y.Z}"
case "$TAG" in v[0-9]*) ;; *) echo "tag '$TAG' must look like v1.2.3" >&2; exit 1 ;; esac
WANT="${TAG#v}"
GRADLE_VERSION=$(sed -n 's/^ *version = "\([^"]*\)".*/\1/p' build.gradle.kts | head -1)
AGENT_VERSION=$(sed -n 's/.*String ARBOR = "\([^"]*\)".*/\1/p' agent/src/dev/danielstephenson/arbor/agent/Versions.java)
[ "$GRADLE_VERSION" = "$WANT" ] || { echo "tag $TAG but build.gradle.kts has version $GRADLE_VERSION" >&2; exit 1; }
[ "$AGENT_VERSION" = "$WANT" ] || { echo "tag $TAG but Versions.ARBOR is $AGENT_VERSION" >&2; exit 1; }
python3 -I scripts/release-notes.py "$WANT" >/dev/null
echo "release version $WANT: build.gradle.kts, Versions.ARBOR and the CHANGELOG section agree"
