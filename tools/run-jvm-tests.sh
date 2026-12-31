#!/bin/sh
# Run the JVM core test suite without any Android device.
# Usage: tools/run-jvm-tests.sh [path-to-javac] [path-to-java]
set -e
cd "$(dirname "$0")/.."

JAVAC="${1:-javac}"
JAVA="${2:-java}"

OUT=build/jvm
rm -rf "$OUT"
mkdir -p "$OUT"

"$JAVAC" -encoding UTF-8 -d "$OUT" \
    $(find app/src/main/java/com/realnews/droid/core -name '*.java') \
    app/src/jvm/com/realnews/droid/core/CoreTests.java

cp test-data/cbr.xml "$OUT/"

"$JAVA" -cp "$OUT" com.realnews.droid.core.CoreTests
