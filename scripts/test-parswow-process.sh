#!/usr/bin/env bash
# Fill real stdout/stderr pipes when session logging is absent or fails.
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [[ -f "$ROOT_DIR/.tools/env.sh" ]]; then
  source "$ROOT_DIR/.tools/env.sh"
fi
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/parswow-process-selftest.XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT
TEST_DIR="$ROOT_DIR/tools/parswow-runtime-selftest"
"$JAVAC" -encoding UTF-8 -d "$WORK_DIR" \
  "$ROOT_DIR/app/src/main/java/com/parswow/core/ProcessHelper.java" \
  "$ROOT_DIR/app/src/main/java/com/parswow/core/Callback.java" \
  "$ROOT_DIR/app/src/main/java/com/parswow/core/SessionLogs.java" \
  "$TEST_DIR/process-stubs/android/os/Process.java" \
  "$TEST_DIR/process-stubs/com/parswow/xenvironment/ImageFs.java" \
  "$TEST_DIR/ProcessOutputSelfTest.java"
"$JAVA" --add-opens java.base/java.lang=ALL-UNNAMED -cp "$WORK_DIR" com.parswow.core.ProcessOutputSelfTest
