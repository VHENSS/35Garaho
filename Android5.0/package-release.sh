#!/usr/bin/env bash
# Build the Android 5.0+ release APK and export it under the public release name.
# Signing: environment variables ZES_KEYSTORE/ZES_KEY_ALIAS/ZES_STORE_PASS/ZES_KEY_PASS
# or a gitignored keystore.properties at the repository root (see keystore.properties.example).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT/Main"
./gradlew :app:assembleRelease "$@"
mkdir -p "$ROOT/dist"
cp -f "$ROOT/Main/app/build/outputs/apk/release/app-release.apk" \
      "$ROOT/dist/35Garaho-Android5.0-release.apk"
shasum -a 256 "$ROOT/dist/35Garaho-Android5.0-release.apk"
