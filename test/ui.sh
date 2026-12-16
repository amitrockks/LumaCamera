#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
lib=app/libs/core-3.5.4.jar
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -classpath "$lib" -d "$temp" app/src/main/java/app/luma/pocket/QrCode.java test/QrTest.java
QR_TEST_CP="$temp:$lib" node test/ui.cjs
