#!/usr/bin/env bash
# Self test of ARBOR_AFTER_JOIN_RE: the delayed-task line counts as seen with one or two players online (a slow server runs
# the task after the next bot joined; measured: a throttled server printed "(online: 2)" for the first bot), not with a
# different player or a missing task.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/test-server-lib.sh
line='[00:00:01] [Server thread/INFO]: [STDOUT]: [arbor/hello-arbor] 40 ticks after join: sent message, action bar and title to ArborBot (online: %s)'
for n in 1 2; do
  printf "$line\n" "$n" | grep -q -- "$ARBOR_AFTER_JOIN_RE" || { echo "online: $n must match" >&2; exit 1; }
done
printf "$line\n" 0 | grep -q -- "$ARBOR_AFTER_JOIN_RE" && { echo "online: 0 must not match" >&2; exit 1; }
printf "${line//ArborBot/ForgeBot}\n" 1 | grep -q -- "$ARBOR_AFTER_JOIN_RE" && { echo "another player must not match" >&2; exit 1; }
echo "after-join line self test: OK"
