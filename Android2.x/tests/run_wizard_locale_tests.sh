#!/usr/bin/env bash
# Plain-JVM contract checks: wizard lifecycle/localization, universal native
# endonyms + per-row textLocale mapping, motion resource keys, and PanelMotion/KYOCERA routing.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then JDK="$JAVA_HOME"
elif [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac" ]; then JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
else JDK="$(cd "$(dirname "$(command -v javac)")/.." && pwd)"; fi
TMP="$(mktemp -d "${TMPDIR:-/tmp}/wizard-locale.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$TMP" \
  "$ROOT/src/zes/grh/core/Languages.java" \
  "$ROOT/tests/WizardLanguageContractTest.java"
"$JDK/bin/java" -cp "$TMP" WizardLanguageContractTest "$ROOT"
