#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
node --test test/cameras.test.cjs
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$temp" app/src/main/java/app/luma/pocket/CameraPlan.java test/CameraPlanTest.java
java -cp "$temp" app.luma.pocket.CameraPlanTest
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$temp" app/src/main/java/app/luma/pocket/PhotoDetail.java test/PhotoDetailTest.java
java -cp "$temp" app.luma.pocket.PhotoDetailTest
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$temp" app/src/main/java/app/luma/pocket/Hdr.java test/HdrTest.java
java -cp "$temp" app.luma.pocket.HdrTest
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$temp" app/src/main/java/app/luma/pocket/Hdr.java app/src/main/java/app/luma/pocket/Stack.java test/StackTest.java
java -cp "$temp" app.luma.pocket.StackTest
lib=app/libs/core-3.5.4.jar
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -classpath "$lib" -d "$temp" app/src/main/java/app/luma/pocket/QrCode.java test/QrTest.java
java -cp "$temp:$lib" app.luma.pocket.QrTest
