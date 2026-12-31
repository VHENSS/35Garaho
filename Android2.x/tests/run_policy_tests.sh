#!/usr/bin/env bash
# Plain-JVM regression checks for the pure Legacy parity policies (no Android runtime).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then JDK="$JAVA_HOME"
elif [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac" ]; then JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
else JDK="$(cd "$(dirname "$(command -v javac)")/.." && pwd)"; fi
TMP="$(mktemp -d "${TMPDIR:-/tmp}/legacy-policy.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$TMP" \
  "$ROOT/src/zes/grh/core/HomeReturnPolicy.java" \
  "$ROOT/src/zes/grh/ui/launcher/WeatherSecretGuard.java" \
  "$ROOT/src/zes/grh/core/theme/ThemePolicy.java" \
  "$ROOT/src/zes/grh/core/theme/TextColorPolicy.java" \
  "$ROOT/src/zes/grh/core/theme/LockScreenInkPolicy.java" \
  "$ROOT/src/zes/grh/core/anim/PanelMotionPolicy.java" \
  "$ROOT/tests/LegacyParityPolicyTest.java" \
  "$ROOT/tests/ThemeMotionPolicyTest.java" \
  "$ROOT/tests/LockScreenInkPolicyTest.java"
"$JDK/bin/java" -cp "$TMP" LegacyParityPolicyTest
"$JDK/bin/java" -cp "$TMP" LockScreenInkPolicyTest
# ThemeMotionPolicyTest also runs source/static contracts and reads files from the clone root.
"$JDK/bin/java" -Dproject.root="$ROOT" -cp "$TMP" ThemeMotionPolicyTest

# JMA weather compliance gate, verbatim metadata, and backup round-trip checks.
# Uses its own temp dir plus android.jar/org.json (see tests/run_b2_tests.sh).
bash "$ROOT/tests/run_b2_tests.sh"
