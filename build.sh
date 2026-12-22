#!/usr/bin/env bash
# 手工构建（不依赖 Gradle）：aapt2 + javac + d8 + zipalign + apksigner
# 需要：JDK 17、Android SDK（platforms/android-34、build-tools/34.0.0）
# 环境变量：JAVA_HOME、ANDROID_SDK_ROOT；SIGN=0 时只产出未签名包（CI 校验用）
set -euo pipefail
cd "$(dirname "$0")"

if [ ! -f app/src/main/res/mipmap-xxxhdpi/ic_launcher.png ]; then
  python3 tools/make-icons.py
fi

SDK="${ANDROID_SDK_ROOT:-$PWD/.tools/android-sdk}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
OUT="build"
VERSION=$(grep -o 'android:versionName="[^"]*"' app/src/main/AndroidManifest.xml | cut -d'"' -f2)
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/compiled.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$OUT/gen" \
  "$OUT/compiled.zip"

find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
"$JAVAC" -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

# shellcheck disable=SC2046
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q ../with-dex.apk classes.dex)
"$BT/zipalign" -p -f 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

mkdir -p dist
if [ "${SIGN:-1}" = "0" ]; then
  cp "$OUT/aligned.apk" dist/ruikekj-v$VERSION-unsigned.apk
  "$BT/aapt2" dump badging dist/ruikekj-v$VERSION-unsigned.apk > "$OUT/badging.txt"
  head -5 "$OUT/badging.txt"
  ls -lh dist/ruikekj-v$VERSION-unsigned.apk
  exit 0
fi
"$BT/apksigner" sign \
  --ks signing/release.keystore \
  --ks-pass "file:signing/keystore.pass" \
  --key-pass "file:signing/keystore.pass" \
  --out dist/ruikekj-v$VERSION.apk \
  "$OUT/aligned.apk"

"$BT/apksigner" verify --verbose dist/ruikekj-v$VERSION.apk
"$BT/aapt2" dump badging dist/ruikekj-v$VERSION.apk > "$OUT/badging.txt"
head -5 "$OUT/badging.txt"
ls -lh dist/ruikekj-v$VERSION.apk
