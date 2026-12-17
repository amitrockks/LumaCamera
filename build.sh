#!/usr/bin/env bash
# Standalone build for Linux or macOS with Android SDK 35 and JDK 17 or 21.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
tools="${TOOLS_DIR:-$sdk/build-tools/35.0.0}"
platform="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
out="${BUILD_DIR:-$PWD/build}"
[ -f "$platform" ] && [ -x "$tools/aapt2" ] || { echo "Install platform android-35 and build-tools 35.0.0. Set ANDROID_SDK_ROOT."; exit 1; }
mkdir -p "$out"
temp=$(mktemp -d "$out/compile.XXXXXX")
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/classes" "$temp/dex"
main=app/src/main
"$tools/aapt2" compile --dir "$main/res" -o "$temp/res.zip"
sed 's/<manifest /<manifest package="app.luma.pocket.beta" /' "$main/AndroidManifest.xml" > "$temp/AndroidManifest.xml"
"$tools/aapt2" link -o "$temp/base.apk" --manifest "$temp/AndroidManifest.xml" --min-sdk-version 29 --target-sdk-version 35 --version-code 5 --version-name 1.4-beta -I "$platform" -A "$main/assets" "$temp/res.zip"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -Xlint:-options -source 8 -target 8 -bootclasspath "$tools/core-lambda-stubs.jar:$platform" -classpath "$PWD/app/libs/core-3.5.4.jar" -d "$temp/classes" "$main"/java/app/luma/pocket/*.java
(cd "$temp/classes"; zip -qr "$temp/classes.jar" .)
"$tools/d8" --release --min-api 29 --lib "$platform" --output "$temp/dex" "$temp/classes.jar" "$PWD/app/libs/core-3.5.4.jar"
(cd "$temp/dex"; zip -q "$temp/base.apk" classes.dex)
"$tools/zipalign" -f -p 4 "$temp/base.apk" "$temp/aligned.apk"
keystore="${LUMA_KEYSTORE:-$HOME/.android/luma-local.p12}"
if [ ! -f "$keystore" ]; then
    mkdir -p "$(dirname "$keystore")"
    keytool -genkeypair -keystore "$keystore" -alias luma -keyalg RSA -keysize 3072 -validity 10000 -storetype PKCS12 -dname "CN=Luma Camera, OU=Personal Android build"
fi
sign_args=(--ks "$keystore" --ks-key-alias luma)
if [ -n "${LUMA_PASSWORD:-}" ]; then sign_args+=(--ks-pass env:LUMA_PASSWORD); fi
"$tools/apksigner" sign "${sign_args[@]}" --out "$out/Luma-Camera-1.4-beta.apk" "$temp/aligned.apk"
"$tools/zipalign" -c -p 4 "$out/Luma-Camera-1.4-beta.apk"
"$tools/apksigner" verify --verbose --print-certs "$out/Luma-Camera-1.4-beta.apk"
echo "Built $out/Luma-Camera-1.4-beta.apk"
