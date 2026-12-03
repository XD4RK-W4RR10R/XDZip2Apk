#!/usr/bin/env bash
set -euo pipefail

# Run from the repository root regardless of the caller's directory.
cd "$(dirname "$0")/.."

SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR" ]; then
  echo "error: ANDROID_SDK_ROOT / ANDROID_HOME is not set to an Android SDK directory" >&2
  exit 1
fi

# Latest installed build-tools (e.g. 36.0.0), not a hardcoded version.
BT="$(ls -d "$SDK_DIR"/build-tools/*/ 2>/dev/null | sort -V | tail -n 1)"
BT="${BT%/}"
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ] || [ ! -x "$BT/d8" ]; then
  echo "error: no usable build-tools (aapt2 + d8) found under $SDK_DIR/build-tools" >&2
  exit 1
fi

# Highest installed platform android.jar (e.g. android-36, android-36.1).
PLATFORM="$(ls -d "$SDK_DIR"/platforms/android-*/ 2>/dev/null | sort -V | tail -n 1)"
PLATFORM="${PLATFORM%/}/android.jar"
if [ ! -f "$PLATFORM" ]; then
  echo "error: no platform android.jar found under $SDK_DIR/platforms" >&2
  exit 1
fi

echo "Stub build: build-tools=$BT platform=$PLATFORM"

WORK="/tmp/apkforge_stub_build"
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/res/mipmap-xxxhdpi" "$WORK/dex"

# Copy placeholder launcher icon
cp app/src/main/res/mipmap-xxxhdpi/ic_launcher.png "$WORK/res/mipmap-xxxhdpi/ic_launcher.png"

# Compile resources & manifest
"$BT/aapt2" compile --dir "$WORK/res" -o "$WORK/res.zip"
"$BT/aapt2" link \
  -o "$WORK/base.apk" \
  -I "$PLATFORM" \
  --manifest stub-src/AndroidManifest.xml \
  "$WORK/res.zip" \
  --min-sdk-version 24 \
  --target-sdk-version 35

# Compile Java -> DEX
javac -source 8 -target 8 -bootclasspath "$PLATFORM" -d "$WORK/classes" stub-src/StubWebActivity.java
"$BT/d8" --lib "$PLATFORM" --min-api 24 --output "$WORK/dex" "$WORK/classes/com/apkforge/stub/"*.class

# Add classes.dex into base.apk
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("/tmp/apkforge_stub_build/base.apk", "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write("/tmp/apkforge_stub_build/dex/classes.dex", "classes.dex")
PY

mkdir -p app/src/main/assets
cp "$WORK/base.apk" app/src/main/assets/apkforge_stub.apk
ls -lh app/src/main/assets/apkforge_stub.apk
