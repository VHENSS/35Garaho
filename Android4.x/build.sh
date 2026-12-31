#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"

# Optional local gitignored signing config (script dir or repository root)
for prop_file in "$ROOT/keystore.properties" "$ROOT/signing.properties" "$ROOT/../keystore.properties" "$ROOT/../signing.properties"; do
  if [ -f "$prop_file" ]; then
    while IFS='=' read -r k v; do
      case "$k" in
        ZES_KEYSTORE|ZES_KEY_ALIAS|ZES_STORE_PASS|ZES_KEY_PASS)
          if [ -z "${!k:-}" ] && [ -n "$v" ]; then
            export "$k=$v"
          fi
          ;;
      esac
    done < <(grep -E '^(ZES_KEYSTORE|ZES_KEY_ALIAS|ZES_STORE_PASS|ZES_KEY_PASS)=' "$prop_file" || true)
  fi
done

# Auto-detect Android SDK
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  if [ -d "$HOME/Library/Android/sdk" ]; then
    SDK="$HOME/Library/Android/sdk"
  elif [ -d "$HOME/Android/Sdk" ]; then
    SDK="$HOME/Android/Sdk"
  fi
fi
if [ -z "$SDK" ] || [ ! -d "$SDK/build-tools" ]; then
  echo "ERROR: Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
  exit 1
fi

# Auto-detect JDK (prefer JAVA_HOME, then Android Studio JBR, then system PATH)
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JDK="$JAVA_HOME"
elif [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac" ]; then
  JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
elif command -v javac >/dev/null 2>&1; then
  JDK="$(cd "$(dirname "$(command -v javac)")/.." && pwd)"
else
  echo "ERROR: JDK (javac/jar/jarsigner/keytool) not found. Set JAVA_HOME." >&2
  exit 1
fi
export JAVA_HOME="$JDK"
export PATH="$JAVA_HOME/bin:$PATH"

BT="$(ls -1d "$SDK"/build-tools/* | sort -V | tail -n 1)"
ANDROID_JAR="$(ls -1 "$SDK"/platforms/android-*/android.jar | sort -V | tail -n 1)"
AAPT2="$BT/aapt2"
D8="$BT/d8"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"

BUILD="$ROOT/build"
GEN="$BUILD/gen"
OBJ="$BUILD/obj"
DEX="$BUILD/dex"
RES_FLAT="$BUILD/res_flat"
DIST="$ROOT/dist"
APK_RAW="$BUILD/unsigned.apk"
APK_SIGNED="$BUILD/signed.apk"

PKG="zes.grh"
PKG_PATH="zes/grh"
MIN_SDK="14"
TARGET_SDK="19"
VERSION_NAME="0.1.2-android4"
APK_BASE="35Garaho-Android4.x"

IS_RELEASE=0
if [ -n "${ZES_KEYSTORE:-}" ] && [ -f "$ZES_KEYSTORE" ] && [ -n "${ZES_KEY_ALIAS:-}" ] && [ -n "${ZES_STORE_PASS:-}" ] && [ -n "${ZES_KEY_PASS:-}" ]; then
  IS_RELEASE=1
  KEYSTORE="$ZES_KEYSTORE"
  KEY_ALIAS="$ZES_KEY_ALIAS"
  STORE_PASS="$ZES_STORE_PASS"
  KEY_PASS="$ZES_KEY_PASS"
  DEBUG_FLAG="false"
  APK_OUT="$DIST/${APK_BASE}-release.apk"
else
  echo "ERROR: Release signing is not configured: missing ZES_KEYSTORE/ZES_KEY_ALIAS/ZES_STORE_PASS/ZES_KEY_PASS or keystore unreadable. Release builds never fall back to a debug key." >&2
  exit 1
fi

rm -rf "$GEN" "$OBJ" "$DEX" "$RES_FLAT" "$APK_RAW" "$APK_SIGNED"
mkdir -p "$GEN" "$OBJ" "$DEX" "$RES_FLAT" "$DIST"

echo "[1/6] Compiling resources with aapt2..."
"$AAPT2" compile --dir "$ROOT/res" -o "$RES_FLAT/res.zip"

echo "[2/6] Linking resources & generating R.java..."
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$GEN" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --no-version-vectors \
  -A "$ROOT/assets" \
  -o "$APK_RAW" \
  "$RES_FLAT/res.zip"

echo "[3/6] Generating BuildConfig.java (DEBUG=$DEBUG_FLAG)..."
mkdir -p "$GEN/$PKG_PATH"
cat > "$GEN/$PKG_PATH/BuildConfig.java" <<EOF
package $PKG;
public final class BuildConfig {
    public static final boolean DEBUG = $DEBUG_FLAG;
    public static final String APPLICATION_ID = "$PKG";
    public static final int VERSION_CODE = 4;
    public static final String VERSION_NAME = "$VERSION_NAME";
    public static final String REPOSITORY_URL = "https://github.com/VHENSS/35Garaho";
}
EOF

echo "[4/6] Compiling pure Java sources (-source 8 -target 8, Dalvik-safe)..."
find "$ROOT/src" "$GEN" -name '*.java' | sort > "$BUILD/sources.txt"
"$JDK/bin/javac" \
  -encoding UTF-8 \
  -source 8 -target 8 \
  -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" \
  -d "$OBJ" \
  @"$BUILD/sources.txt"

echo "[5/6] Dexing with d8 (-> DEX 035)..."
"$JDK/bin/jar" cf "$BUILD/classes.jar" -C "$OBJ" .
"$D8" --min-api 14 --lib "$ANDROID_JAR" --output "$DEX" "$BUILD/classes.jar"

MAGIC="$(od -An -tx1 -N8 "$DEX/classes.dex" | tr -d ' \n')"
if [ "$MAGIC" != "6465780a30333500" ]; then
  echo "ERROR: Expected DEX 035 magic (6465780a30333500), got $MAGIC" >&2
  exit 1
fi
echo "      Verified classes.dex magic = dex\\n035\\0"

(cd "$DEX" && zip -q -u "$APK_RAW" classes.dex)

echo "[6/6] Signing (v1 JAR ONLY: SHA1withRSA + SHA1 digest) & zipaligning..."
if [ "$IS_RELEASE" -eq 0 ] && [ ! -f "$KEYSTORE" ]; then
  "$JDK/bin/keytool" -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storetype JKS \
    -storepass "$STORE_PASS" \
    -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 2048 -sigalg SHA1withRSA \
    -validity 10000 \
    -dname "CN=35Garaho Debug,O=35Garaho,C=CN" >/dev/null 2>&1
fi

"$ZIPALIGN" -f 4 "$APK_RAW" "$APK_SIGNED"
"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$STORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled false \
  --v4-signing-enabled false \
  --min-sdk-version "$MIN_SDK" \
  --out "$APK_OUT" \
  "$APK_SIGNED"

"$APKSIGNER" verify --min-sdk-version "$MIN_SDK" --verbose "$APK_OUT"
ls -lh "$APK_OUT"
shasum -a 256 "$APK_OUT"
