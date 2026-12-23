#!/usr/bin/env bash
cd "$(dirname "$0")"
export ANDROID_SDK_ROOT="$HOME/Library/Android/sdk"
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
export LUMA_KEYSTORE="$HOME/.android/luma-local.p12"
export TOOLS_DIR=$(find "$ANDROID_SDK_ROOT/build-tools" -maxdepth 1 -mindepth 1 | sort -V | tail -n 1)
export ANDROID_JAR=$(find "$ANDROID_SDK_ROOT/platforms" -name "android.jar" | sort -V | tail -n 1)
bash build.sh
