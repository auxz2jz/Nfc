#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
PLATFORM_JAR="${PLATFORM_JAR:?Set PLATFORM_JAR to Android API 35 android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:?Set BUILD_TOOLS to Android build-tools 35.0.0 directory}"
OUT="${OUT:-$ROOT/build/manual}"
KEYSTORE="${KEYSTORE:-$ROOT/build/test-signing.jks}"
mkdir -p "$OUT" "$(dirname "$KEYSTORE")"
rm -rf "$OUT/classes" "$OUT/dex" "$OUT/generated"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/generated"
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/res.zip"
"$BUILD_TOOLS/aapt2" link -I "$PLATFORM_JAR" --manifest "$ROOT/app/src/main/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 3 --version-name 0.1.2 --java "$OUT/generated" -o "$OUT/resources.apk" "$OUT/res.zip"
mapfile -t SOURCES < <(find "$ROOT/app/src/main/java" "$OUT/generated" -name '*.java')
if command -v javac >/dev/null 2>&1; then
  javac -source 8 -target 8 -bootclasspath "$PLATFORM_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$OUT/classes" "${SOURCES[@]}"
else
  java -jar "${ECJ_JAR:?Set ECJ_JAR to Eclipse Java compiler jar if javac is not installed}" -source 8 -target 8 -proc:none -bootclasspath "$PLATFORM_JAR:$BUILD_TOOLS/core-lambda-stubs.jar" -d "$OUT/classes" "${SOURCES[@]}"
fi
rm -f "$OUT/classes.jar"
(cd "$OUT/classes" && zip -q -r "$OUT/classes.jar" .)
"$BUILD_TOOLS/d8" --release --min-api 26 --lib "$PLATFORM_JAR" --output "$OUT/dex" "$OUT/classes.jar"
cp "$OUT/resources.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes*.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android -keypass android -alias zaknfctest -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=ZAK NFC Tools Test Build,O=Local Development,C=US' >/dev/null 2>&1
fi
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android --ks-key-alias zaknfctest --out "$OUT/ZAK-NFC-Tools-v0.1.2.apk" "$OUT/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose "$OUT/ZAK-NFC-Tools-v0.1.2.apk"
