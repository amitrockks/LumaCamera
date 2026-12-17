#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
bt="${TOOLS_DIR:-$sdk/build-tools/35.0.0}"
jar="${ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
out="${BUILD_DIR:-$PWD/build}"
mkdir -p "$out"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
"$bt/aapt2" link --manifest AndroidManifest.xml --min-sdk-version 29 --target-sdk-version 35 --version-code 1 --version-name 1.0 -I "$jar" -o "$temp/app.apk"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -encoding UTF-8 -bootclasspath "$bt/core-lambda-stubs.jar:$jar" -d "$temp" *.java
"$bt/d8" --lib "$jar" --min-api 29 --output "$temp" "$temp"/app/luma/requesttest/*.class
(cd "$temp"; zip -q app.apk classes.dex)
"$bt/zipalign" -f 4 "$temp/app.apk" "$temp/test.apk"
key="$out/request-test.p12"
if [ ! -f "$key" ]; then
  keytool -genkeypair -alias test -keystore "$key" -storepass android -keyalg RSA -validity 3650 -dname "CN=Luma Test Only"
fi
"$bt/apksigner" sign --ks "$key" --ks-pass pass:android --out "$out/Luma-Request-Test.apk" "$temp/test.apk"
"$bt/apksigner" verify "$out/Luma-Request-Test.apk"
