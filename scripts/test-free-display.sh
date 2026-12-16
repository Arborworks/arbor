#!/usr/bin/env bash
# Self test of arbor_free_display (scripts/test-server-lib.sh): it must skip displays that are taken, by socket or lock file.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/test-server-lib.sh
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export ARBOR_X11_DIR="$T/x11" ARBOR_X11_LOCK_DIR="$T/lock"; mkdir -p "$ARBOR_X11_DIR" "$ARBOR_X11_LOCK_DIR"
[ "$(arbor_free_display)" = ":91" ] || { echo "empty folders: expected :91, got $(arbor_free_display)" >&2; exit 1; }
touch "$ARBOR_X11_DIR/X91"
[ "$(arbor_free_display)" = ":92" ] || { echo "socket X91 taken: expected :92, got $(arbor_free_display)" >&2; exit 1; }
touch "$ARBOR_X11_LOCK_DIR/.X92-lock"
[ "$(arbor_free_display)" = ":93" ] || { echo "lock .X92-lock taken: expected :93, got $(arbor_free_display)" >&2; exit 1; }
for n in $(seq 93 190); do touch "$ARBOR_X11_DIR/X$n"; done
! arbor_free_display >/dev/null || { echo "all taken: expected failure" >&2; exit 1; }
echo "free display self test: OK"
