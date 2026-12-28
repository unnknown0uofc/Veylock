#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
L=${TEST_LIBS:-test-libs}
SQLITE_JAR=${SQLITE_JAR:-$(ls "$L"/sqlite-jdbc*.jar 2>/dev/null | head -n 1)}
bash build.sh >/dev/null
rm -rf build/test && mkdir -p build/test
javac -nowarn --release 17 -encoding UTF-8 -cp "$L/*:build/classes:libs/stubs.jar" \
  -d build/test $(find src/test/java -name '*.java')
CP="build/test:build/classes:$L/*:libs/stubs.jar"
java -cp "$CP" com.unknownofc.veylock.core.auth.CoreTests
java -cp "$CP" com.unknownofc.veylock.core.auth.MoreTests "$SQLITE_JAR"
java -cp "$CP" com.unknownofc.veylock.core.auth.LinkTests
java -cp "$CP" com.unknownofc.veylock.core.auth.FeatureTests "$SQLITE_JAR"
java -cp "$CP" com.unknownofc.veylock.core.auth.SecurityTests
java -cp "$CP" com.unknownofc.veylock.core.discord.DiscordBotTests
java -cp "$CP" com.unknownofc.veylock.common.RuntimeTests
java -cp "$CP" com.unknownofc.veylock.common.WindowTests
java -cp "$CP" com.unknownofc.veylock.paper.GateTests
java -cp "$CP" com.unknownofc.veylock.bukkit.GuardTests
java -cp "$CP" com.unknownofc.veylock.velocity.HoldTests
