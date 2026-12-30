#!/usr/bin/env bash
# Check the typing order of pasted text and key presses sent to the guest.
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -f "$ROOT_DIR/.tools/env.sh" ]]; then
  source "$ROOT_DIR/.tools/env.sh"
fi
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/wehavephones-guest-input-selftest.XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -d "$WORK_DIR" \
  "$ROOT_DIR/tools/wehavephones-guest-input-selftest/GuestInputQueueSelfTest.java" \
  "$ROOT_DIR/app/src/main/java/com/wehavephones/widget/GuestInputQueue.java"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$WORK_DIR" com.wehavephones.widget.GuestInputQueueSelfTest
