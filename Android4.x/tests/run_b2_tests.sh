#!/usr/bin/env bash
# Pure-JVM regression checks: 気象業務法 JMA-only gate, verbatim metadata
# parsing, TLS-failure classification, and Backup round-trip of orientation,
# Modern theme, text RGB, and panel motion preferences.
#
# No Android runtime and no device are needed. The only Android artifacts used are
# android.jar (compile interface), aapt2 (generates R.java for the resource-backed
# BackupCatalog) and two tiny Looper/Handler test shims so Compat's static
# initialiser can load in a plain JVM. Never runs build.sh and never signs anything.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then JDK="$JAVA_HOME"
elif [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac" ]; then JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
else JDK="$(cd "$(dirname "$(command -v javac)")/.." && pwd)"; fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  if [ -d "$HOME/Library/Android/sdk" ]; then SDK="$HOME/Library/Android/sdk"
  elif [ -d "$HOME/Android/Sdk" ]; then SDK="$HOME/Android/Sdk"; fi
fi
if [ -z "$SDK" ] || [ ! -d "$SDK/platforms" ]; then
  echo "ERROR: Android SDK not found. Set ANDROID_HOME." >&2; exit 1
fi
ANDROID_JAR="$(ls -1 "$SDK"/platforms/android-*/android.jar | sort -V | tail -n 1)"
BT="$(ls -1d "$SDK"/build-tools/* | sort -V | tail -n 1)"
AAPT2="$BT/aapt2"

JSON="${ORG_JSON_JAR:-}"
if [ -z "$JSON" ]; then
  JSON="$(find "$HOME/.gradle/caches/modules-2/files-2.1/org.json/json" -name 'json-*.jar' 2>/dev/null | sort | tail -n 1 || true)"
fi
if [ -z "$JSON" ] || [ ! -f "$JSON" ]; then
  echo "ERROR: org.json runtime jar not found (set ORG_JSON_JAR to a json-*.jar)." >&2; exit 1
fi

TMP="$(mktemp -d "${TMPDIR:-/tmp}/garaho-b2.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/gen" "$TMP/out" "$TMP/shim" "$TMP/shimsrc/android/os"

# --- R.java from the current resources (read-only; aapt2 writes only into $TMP). ---
"$AAPT2" compile --dir "$ROOT/res" -o "$TMP/res.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$ROOT/AndroidManifest.xml" \
  --java "$TMP/gen" --min-sdk-version 14 --target-sdk-version 19 \
  --no-version-vectors -A "$ROOT/assets" -o "$TMP/res.apk" "$TMP/res.zip" >/dev/null
cat > "$TMP/gen/zes/grh/BuildConfig.java" <<'EOF'
package zes.grh;
public final class BuildConfig {
    public static final boolean DEBUG = false;
    public static final String APPLICATION_ID = "zes.grh";
    public static final int VERSION_CODE = 4;
    public static final String VERSION_NAME = "0.1.2-android4";
    public static final String REPOSITORY_URL = "https://github.com/VHENSS/35Garaho";
}
EOF

# --- Minimal android.os shims so Compat's static initialiser loads in a plain JVM. ---
cat > "$TMP/shimsrc/android/os/Looper.java" <<'EOF'
package android.os;
public class Looper { public static Looper getMainLooper() { return null; } }
EOF
cat > "$TMP/shimsrc/android/os/Handler.java" <<'EOF'
package android.os;
public class Handler {
    public Handler(Looper looper) {}
    public boolean post(Runnable runnable) { return false; }
}
EOF
"$JDK/bin/javac" -source 8 -target 8 -Xlint:-options -d "$TMP/shim" \
  "$TMP/shimsrc/android/os/Looper.java" "$TMP/shimsrc/android/os/Handler.java" 2>/dev/null

# --- Compile only the dependency closure of the two B2 tests. ---
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$ANDROID_JAR:$JSON" -sourcepath "$ROOT/src:$TMP/gen" -d "$TMP/out" \
  "$ROOT/tests/JmaCompliancePolicyTest.java" \
  "$ROOT/tests/BackupRoundTripPolicyTest.java"

RUN_CP="$TMP/out:$TMP/shim:$JSON:$ANDROID_JAR"
"$JDK/bin/java" -cp "$RUN_CP" JmaCompliancePolicyTest
"$JDK/bin/java" -cp "$RUN_CP" BackupRoundTripPolicyTest
echo "B2 tests OK"
