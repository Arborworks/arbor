#!/usr/bin/env bash
# Self test of arbor_failure_report (scripts/test-server-lib.sh): a log with a stalled tick loop and a keepalive kick is
# reported as host overload (and kept when asked); a healthy log is silent.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/test-server-lib.sh
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
cd "$T"
cat > healthy.log <<'LOG'
[00:00:01] [Server thread/INFO]: Done (3.2s)! For help, type "help"
[00:00:30] [Server thread/WARN]: Can't keep up! Is the server overloaded? Running 2338ms or 46 ticks behind
[00:00:40] [Server thread/INFO]: ArborBot lost connection: Disconnected
LOG
cat > stalled.log <<'LOG'
[00:00:01] [Server thread/INFO]: Done (3.2s)! For help, type "help"
[00:01:10] [Server thread/WARN]: Can't keep up! Is the server overloaded? Running 69271ms or 1385 ticks behind
[00:01:10] [Server thread/WARN]: Can't keep up! Is the server overloaded? Running 4000ms or 80 ticks behind
[00:01:10] [Server thread/INFO]: ArborBot lost connection: Timed out
LOG
[ -z "$(arbor_failure_report healthy.log 2>&1)" ] || { echo "a healthy log must be silent" >&2; exit 1; }
out=$(arbor_failure_report stalled.log 2>&1)
case "$out" in *"stalled up to 69271 ms and kicked 1 player(s)"*) ;; *) echo "stalled log not reported: $out" >&2; exit 1;; esac
[ -z "$(arbor_failure_report missing.log 2>&1)" ] || { echo "a missing log must be silent" >&2; exit 1; }
ARBOR_KEEP_LOG_DIR="$T/keep" arbor_failure_report stalled.log >/dev/null 2>&1
ls "$T"/keep/*stalled.log >/dev/null || { echo "the log was not kept" >&2; exit 1; }
echo "failure report self test: OK"
