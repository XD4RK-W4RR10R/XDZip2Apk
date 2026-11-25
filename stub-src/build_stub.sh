#!/usr/bin/env bash
set -euo pipefail

BT="$ANDROID_SDK_ROOT/build-tools/36.0.0"
PLATFORM="$ANDROID_SDK_ROOT/platforms/android-36/android.jar"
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
