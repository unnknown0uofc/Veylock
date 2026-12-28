#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/fetch.sh
VERSION=1.2.0
W=build/legacy
P=com/unknownofc/veylock
[ -f libs/stubs.jar ] || bash build.sh >/dev/null
LIBS=$(fetch "$PAPER/org/spigotmc/spigot-api/1.16.5-R0.1-SNAPSHOT/spigot-api-1.16.5-R0.1-20210611.041013-99-shaded.jar" 0041d10074bab41d0b646d574a3a5b27e4d9d219c48d35b57657a4b03118ec50)
LIBS=$LIBS:$(fetch "$CENTRAL/io/netty/netty-all/4.1.25.Final/netty-all-4.1.25.Final.jar" 972642d0037706485747d34ce50fd67a15f0ed3d8a781882d683824c9977bc86)
LIBS=$LIBS:$(fetch https://libraries.minecraft.net/com/mojang/authlib/2.3.31/authlib-2.3.31.jar 0eeaf7d0b7eb698f17218c7ead14c020063655796bd40062a048e1622a729eb2)
LIBS=$LIBS:$(fetch "$CENTRAL/org/apache/logging/log4j/log4j-core/2.8.1/log4j-core-2.8.1.jar" 815a73e20e90a413662eefe8594414684df3d5723edcd76070e1a5aee864616e)
LIBS=$LIBS:$(fetch "$CENTRAL/org/apache/logging/log4j/log4j-api/2.8.1/log4j-api-2.8.1.jar" 1205ab764b1326f7d96d99baa4a4e12614599bf3d735790947748ee116511fa2)
LIBS=$LIBS:$PWD/libs/stubs.jar
rm -rf $W && mkdir -p $W/src/$P/paper $W/yaml $W/classes $W/jar build/libs
cp -r src/main/java/$P/{api,core,common,bukkit} $W/src/$P/
cp -r src/main/java/$P/paper/api $W/src/$P/paper/
rm $W/src/$P/common/{Text,Slf4jLogger}.java
cp -r java8/. legacy/src/main/java/. $W/src/
snakeyaml $W/yaml
sed -i 's/org\.yaml\.snakeyaml/com.unknownofc.veylock.lib.snakeyaml/g' $(grep -rl 'org\.yaml\.snakeyaml' $W/src)
javac -proc:none -nowarn -Xlint:none --release 17 -encoding UTF-8 -d $W/classes $(find $W/yaml -name '*.java') 2>&1 | grep -v '^Note:' || true
javac -proc:none -Xlint:all,-serial,-processing,-classfile,-path,-options -Werror --release 17 -encoding UTF-8 \
  -cp "$W/classes:$LIBS" -d $W/classes $(find $W/src -name '*.java')
jar --create --file $W/new.jar -C $W/classes .
java8 $W/new.jar $W/old.jar "$LIBS"
(cd $W/jar && unzip -q ../old.jar && rm -rf META-INF)
{ cat legacy/config-note.txt; cat src/main/resources/config.yml; } > $W/jar/config.yml
cp src/main/resources/messages_en.yml legacy/src/main/resources/plugin.yml $W/jar/
licenses $W/jar
printf 'Implementation-Title: Veylock\nImplementation-Version: %s\nImplementation-Vendor: unknown\nImplementation-URL: https://unknownofc.com/\n' $VERSION > $W/manifest.txt
jar --create --file build/libs/Veylock-legacy-$VERSION.jar --manifest $W/manifest.txt --date=2026-12-28T00:00:00Z -C $W/jar .
echo "Built build/libs/Veylock-legacy-$VERSION.jar"
