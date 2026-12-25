#!/usr/bin/env bash
# Copyright (c) 2026 CallMeLewis
# Build the Mini-AA APK with the Android SDK tools.
# Usage: bash mini-aa/build.sh [output.apk]
# The release archive comes from artifacts/entrynav2-aa-<VERSION>-armhf.tar (python tools/package_release.py).
# Build files and the debug keystore go under artifacts/, which git ignores.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
VERSION="$(tr -d '\r\n' < "$ROOT/VERSION")"
ARCHIVE="${MINI_AA_ARCHIVE:-$ROOT/artifacts/entrynav2-aa-$VERSION-armhf.tar}"
BUILD="${MINI_AA_BUILD:-$ROOT/artifacts/mini-aa-build}"
CACHE="${MINI_AA_CACHE:-$ROOT/artifacts/mini-aa-cache}"
OUT="${1:-$ROOT/artifacts/mini-aa-1.0.apk}"
PACKAGE="dev/entrynav2/miniaa"
JSCH_VERSION="0.2.21"
JSCH_SHA256="2330df0841be84eefa7c6ba4b5a2c98faa153855c80a5af418fdedacc2a4bc5b"
ZXING_VERSION="3.5.3"
ZXING_SHA256="8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82"

mkdir -p "$(dirname "$OUT")"
OUT="$(cd "$(dirname "$OUT")" && pwd)/$(basename "$OUT")"

[ -f "$ARCHIVE" ] || {
    echo "FAIL: missing $ARCHIVE: run python tools/package_release.py first" >&2
    exit 1
}

find_sdk() {
    if [ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME" ]; then
        printf '%s\n' "$ANDROID_HOME"
    elif [ -n "${ANDROID_SDK_ROOT:-}" ] && [ -d "$ANDROID_SDK_ROOT" ]; then
        printf '%s\n' "$ANDROID_SDK_ROOT"
    elif [ -n "${HOME:-}" ] && [ -d "$HOME/AppData/Local/Android/Sdk" ]; then
        printf '%s\n' "$HOME/AppData/Local/Android/Sdk"
    elif [ -n "${LOCALAPPDATA:-}" ] && [ -d "$(cygpath -u "$LOCALAPPDATA")/Android/Sdk" ]; then
        printf '%s\n' "$(cygpath -u "$LOCALAPPDATA")/Android/Sdk"
    else
        echo "FAIL: Android SDK not found. Set ANDROID_HOME." >&2
        exit 1
    fi
}

SDK="$(find_sdk)"
BUILD_TOOLS="$SDK/build-tools/35.0.1"
[ -d "$BUILD_TOOLS" ] || BUILD_TOOLS="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
PLATFORM_JAR="$SDK/platforms/android-34/android.jar"
[ -f "$PLATFORM_JAR" ] || PLATFORM_JAR="$(find "$SDK/platforms" -mindepth 1 -maxdepth 1 -type d -name 'android-*' | sort -V | tail -1)/android.jar"
[ -f "$PLATFORM_JAR" ] || { echo "FAIL: no Android platform in $SDK/platforms" >&2; exit 1; }
AAPT2="$BUILD_TOOLS/aapt2.exe"
D8="$BUILD_TOOLS/d8.bat"
ZIPALIGN="$BUILD_TOOLS/zipalign.exe"
APKSIGNER="$BUILD_TOOLS/apksigner.bat"
for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER"; do
    [ -f "$tool" ] || { echo "FAIL: missing $tool" >&2; exit 1; }
done

JDK_BIN=""
for candidate in "${JAVA_HOME:-}/bin" "/c/Program Files/Java/jdk-23/bin" "/c/Program Files/Java/latest/bin"; do
    if [ -n "$candidate" ] && [ -x "$candidate/javac.exe" ]; then
        JDK_BIN="$candidate"
        break
    fi
done
if [ -n "$JDK_BIN" ]; then
    JAVAC="$JDK_BIN/javac.exe"
    JAVA="$JDK_BIN/java.exe"
    KEYTOOL="$JDK_BIN/keytool.exe"
    JAR="$JDK_BIN/jar.exe"
else
    JAVAC="$(command -v javac)"
    JAVA="$(command -v java)"
    KEYTOOL="$(command -v keytool)"
    JAR="$(command -v jar)"
fi

mkdir -p "$BUILD/libs" "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/res" "$BUILD/gen" "$BUILD/assets" "$CACHE"
rm -rf "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/res" "$BUILD/gen" "$BUILD/assets"
mkdir -p "$BUILD/classes" "$BUILD/test-classes" "$BUILD/dex" "$BUILD/res" "$BUILD/gen" "$BUILD/assets/licenses"
cp "$ARCHIVE" "$BUILD/assets/update.tar"
printf '%s\n' "$VERSION" > "$BUILD/assets/update-version.txt"
[ -f "$HERE/assets/licenses/jsch.txt" ] || { echo "FAIL: missing JSch licence" >&2; exit 1; }
[ -f "$HERE/assets/licenses/zxing.txt" ] || { echo "FAIL: missing ZXing licence" >&2; exit 1; }
cp "$HERE"/assets/licenses/*.txt "$BUILD/assets/licenses/"
JSCH="$CACHE/jsch-$JSCH_VERSION.jar"
if [ ! -f "$JSCH" ]; then
    curl -fsSL --retry 3 -o "$JSCH.tmp" \
        "https://repo1.maven.org/maven2/com/github/mwiede/jsch/$JSCH_VERSION/jsch-$JSCH_VERSION.jar"
    mv "$JSCH.tmp" "$JSCH"
fi
echo "$JSCH_SHA256  $JSCH" | sha256sum -c - >/dev/null
ZXING="$CACHE/zxing-core-$ZXING_VERSION.jar"
if [ ! -f "$ZXING" ]; then
    curl -fsSL --retry 3 -o "$ZXING.tmp" \
        "https://repo1.maven.org/maven2/com/google/zxing/core/$ZXING_VERSION/core-$ZXING_VERSION.jar"
    mv "$ZXING.tmp" "$ZXING"
fi
echo "$ZXING_SHA256  $ZXING" | sha256sum -c - >/dev/null

echo "== unit tests =="
"$JAVAC" --release 8 -encoding UTF-8 -Xlint:-options \
    -classpath "$(cygpath -w "$ZXING");$(cygpath -w "$PLATFORM_JAR");$(cygpath -w "$JSCH")" \
    -d "$BUILD/test-classes" \
    "$HERE/src/$PACKAGE/AudioWifiSetting.java" \
    "$HERE/src/$PACKAGE/CarLink.java" \
    "$HERE/src/$PACKAGE/CarNetwork.java" \
    "$HERE/src/$PACKAGE/HeadUnit.java" \
    "$HERE/src/$PACKAGE/MiniJson.java" \
    "$HERE/src/$PACKAGE/QrDecoder.java" \
    "$HERE/src/$PACKAGE/ReleaseVersion.java" \
    "$HERE/src/$PACKAGE/UpdateClient.java" \
    "$HERE/src/$PACKAGE/WifiJoin.java" \
    "$HERE/test/$PACKAGE/AudioWifiSettingTest.java" \
    "$HERE/test/$PACKAGE/CarLinkTest.java" \
    "$HERE/test/$PACKAGE/UpdateClientTest.java"
TEST_CP="$(cygpath -w "$BUILD/test-classes");$(cygpath -w "$ZXING");$(cygpath -w "$PLATFORM_JAR");$(cygpath -w "$JSCH")"
"$JAVA" -cp "$TEST_CP" dev.entrynav2.miniaa.AudioWifiSettingTest
"$JAVA" -cp "$TEST_CP" dev.entrynav2.miniaa.CarLinkTest
"$JAVA" -cp "$TEST_CP" dev.entrynav2.miniaa.UpdateClientTest

echo "== resources =="
"$AAPT2" compile --dir "$HERE/res" -o "$BUILD/res.zip"
"$AAPT2" link -o "$BUILD/base.apk" \
    -I "$(cygpath -w "$PLATFORM_JAR")" \
    --manifest "$(cygpath -w "$HERE/AndroidManifest.xml")" \
    -A "$(cygpath -w "$BUILD/assets")" \
    --java "$(cygpath -w "$BUILD/gen")" \
    --min-sdk-version 26 --target-sdk-version 34 \
    "$(cygpath -w "$BUILD/res.zip")"

echo "== Java and dex =="
SOURCES=()
while IFS= read -r source; do
    SOURCES+=("$source")
done < <(find "$HERE/src" "$BUILD/gen" -name '*.java' | sort)
"$JAVAC" --release 8 -encoding UTF-8 -Xlint:-options \
    -classpath "$(cygpath -w "$PLATFORM_JAR");$(cygpath -w "$JSCH");$(cygpath -w "$ZXING")" \
    -d "$BUILD/classes" "${SOURCES[@]}"
"$JAR" cf "$BUILD/classes.jar" -C "$BUILD/classes" .
(cd "$BUILD" && cmd.exe //c "$(cygpath -w "$D8")" --release --min-api 26 \
    --lib "$(cygpath -w "$PLATFORM_JAR")" --output "$(cygpath -w "$BUILD/dex")" \
    "$(cygpath -w "$BUILD/classes.jar")" "$(cygpath -w "$JSCH")" "$(cygpath -w "$ZXING")" \
    2>&1) | tee "$BUILD/d8.log"

echo "== package and sign =="
python - "$BUILD/base.apk" "$BUILD/dex/classes.dex" "$BUILD/unsigned.apk" <<'PY'
import sys, zipfile
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(base) as src, zipfile.ZipFile(out, "w") as dst:
    for info in src.infolist():
        dst.writestr(info, src.read(info.filename))
    dst.write(dex, "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
PY
"$ZIPALIGN" -f 4 "$(cygpath -w "$BUILD/unsigned.apk")" "$(cygpath -w "$BUILD/aligned.apk")"
KEYSTORE="$CACHE/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    "$KEYTOOL" -genkeypair -keystore "$(cygpath -w "$KEYSTORE")" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Mini-AA Debug" >/dev/null 2>&1
fi
(cd "$BUILD" && cmd.exe //c "$(cygpath -w "$APKSIGNER")" sign \
    --ks "$(cygpath -w "$KEYSTORE")" --ks-pass pass:android --key-pass pass:android \
    --ks-key-alias androiddebugkey \
    --out "$(cygpath -w "$OUT")" "$(cygpath -w "$BUILD/aligned.apk")" 2>&1) | tee "$BUILD/apksigner.log"
(cd "$BUILD" && cmd.exe //c "$(cygpath -w "$APKSIGNER")" verify --verbose --print-certs \
    "$(cygpath -w "$OUT")" 2>&1) | tee "$BUILD/verify.log"

echo "APK: $OUT"
