#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/fetch.sh
legacy/build.sh >/dev/null
W=build/legacy/test
api() { fetch "$PAPER/org/spigotmc/spigot-api/$1-R0.1-SNAPSHOT/spigot-api-$1-R0.1-$2-shaded.jar" "$3"; }
central() { fetch "$CENTRAL/$1" "$2"; }
authlib() { fetch "https://libraries.minecraft.net/com/mojang/authlib/$1/authlib-$1.jar" "$2"; }
LANG3=$(central org/apache/commons/commons-lang3/3.5/commons-lang3-3.5.jar 8ac96fc686512d777fca85e144f196cd7cfe0c0aec23127229497d1a38ff651c)
NETTY=$(central io/netty/netty-all/4.1.25.Final/netty-all-4.1.25.Final.jar 972642d0037706485747d34ce50fd67a15f0ed3d8a781882d683824c9977bc86)
LOG=$(central org/apache/logging/log4j/log4j-core/2.8.1/log4j-core-2.8.1.jar 815a73e20e90a413662eefe8594414684df3d5723edcd76070e1a5aee864616e):$(central org/apache/logging/log4j/log4j-api/2.8.1/log4j-api-2.8.1.jar 1205ab764b1326f7d96d99baa4a4e12614599bf3d735790947748ee116511fa2)
V8=$(api 1.8.8 20160221.082514-43 2e192832b9ddb70d89b376559282969371d9b062110d5b93aa698ae9784f8608):$(central io/netty/netty-all/4.0.23.Final/netty-all-4.0.23.Final.jar 50510e9c9874b539b98ef931fe7eeeb002f6b5b1976ea37669b9493426294561):$(authlib 1.5.21 ce7a9c86ebebf30b89929026f4a0a3c58ce0f4d47937d6dc086ae4fd0c77544a)
V8=$V8:$(central org/apache/logging/log4j/log4j-core/2.0-beta9/log4j-core-2.0-beta9.jar dcde6033b205433d6e9855c93740f798951fa3a3f252035a768d9f356fde806d):$(central org/apache/logging/log4j/log4j-api/2.0-beta9/log4j-api-2.0-beta9.jar eb0ca9bdd938f80711152a758d6bc331a8b0d769199d457294dc67ed03f73498)
V12=$(api 1.12.2 20180712.012057-156 4cf81f8d3c348c2d931810b93fcd0ba7acd6fc59c8594e0e67523220762e56a9):$NETTY:$(authlib 1.5.25 c8a095123be93c59d4ac29e4a0616495b3d479ac65913cb719a81ee583e9dfcd):$LOG
V16=$(api 1.16.5 20210611.041013-99 0041d10074bab41d0b646d574a3a5b27e4d9d219c48d35b57657a4b03118ec50):$NETTY:$(authlib 2.3.31 0eeaf7d0b7eb698f17218c7ead14c020063655796bd40062a048e1622a729eb2):$LOG
CORE=com/unknownofc/veylock/core/auth
rm -rf $W && mkdir -p $W/src/$CORE $W/classes
cp -r legacy/src/test/java/. $W/src/
cp src/test/java/$CORE/{CoreTests,TestSupport}.java $W/src/$CORE/
sed -i 's/org\.yaml\.snakeyaml/com.unknownofc.veylock.lib.snakeyaml/g' $(grep -rl 'org\.yaml\.snakeyaml' $W/src)
cp -r build/legacy/classes/. $W/classes/
javac -proc:none -nowarn -Xlint:none --release 17 -encoding UTF-8 -cp "$W/classes:$V8" -d $W/classes $(find $W/src -name '*.java') 2>&1 | grep -v '^Note:' || true
cp src/main/resources/*.yml $W/classes/
jar --create --file $W/new.jar -C $W/classes .
java8 $W/new.jar $W/old.jar "$V16:libs/stubs.jar"
for libs in "$V8" "$V12" "$V16"; do
  "${JAVA8:-java}" -Dfile.encoding=UTF-8 -Dlog4j.configurationFile=legacy/src/test/log4j2.xml -cp "$W/old.jar:$libs:$LANG3" \
    com.unknownofc.veylock.legacy.LegacyTests src/main/resources/messages_en.yml legacy/src/test/log4j2.xml | grep -E 'RESULT|FAIL'
done
