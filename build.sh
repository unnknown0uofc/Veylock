#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
VERSION=1.2.0
STUBS=libs/stubs.jar
if [ ! -f "$STUBS" ] || [ -n "$(find stubs/src -newer "$STUBS" -name '*.java')" ]; then
  rm -rf build/stubs && mkdir -p build/stubs
  javac -nowarn --release 17 -d build/stubs $(find stubs/src -name '*.java')
  mkdir -p libs && (cd build/stubs && jar cf ../../$STUBS .)
fi
rm -rf build/classes && mkdir -p build/classes/META-INF build/libs
javac -Xlint:all -Xlint:-serial -Xlint:-processing -Werror --release 17 -encoding UTF-8 \
  -cp "$STUBS" -d build/classes $(find src/main/java -name '*.java')
cp -r src/main/resources/. build/classes/
cp LICENSE build/classes/META-INF/LICENSE
cat > build/manifest.txt <<MF
Implementation-Title: Veylock
Implementation-Version: $VERSION
Implementation-Vendor: unknown
Implementation-URL: https://unknownofc.com/
MF
(cd build/classes && jar --create --file ../libs/Veylock-$VERSION.jar --manifest ../manifest.txt --date=2026-12-28T00:00:00Z .)
echo "Built build/libs/Veylock-$VERSION.jar"
