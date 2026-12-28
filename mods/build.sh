#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/fetch.sh
VERSION=1.2.0
P=com/unknownofc/veylock
INTERMEDIARY=$FABRIC/net/fabricmc/intermediary
MCP=$FORGE/de/oceanlabs/mcp/mcp_config

group() {
  MIXIN=JAVA_21 LOADER=lowcodefml NAMES="" SRG="" OLD="" EXTRA=""
  case $1 in
    26.x)
      MINECRAFT=26.4.1 RELEASE=25 JAVA=25 FABRIC_RANGE='>=26.1 <27' FORGE_RANGE='[26.1,27)' FABRIC_LOADER=0.18.0
      PARTS="main config window" ;;
    1.21.11)
      MINECRAFT=1.21.11 RELEASE=21 JAVA=21 FABRIC_RANGE='1.21.11' FORGE_RANGE='[1.21.11,1.21.12)' FABRIC_LOADER=0.17.0
      PARTS="main config window" NAMES=f45b9530d0becae596fd48743e3ee1733cc2cdc69128cdb7d8d3571de163ab87 ;;
    1.21.4)
      MINECRAFT=1.21.4 RELEASE=21 JAVA=21 FABRIC_RANGE='1.21.4' FORGE_RANGE='[1.21.4,1.21.5)' FABRIC_LOADER=0.16.9
      PARTS="main config chat bar room spot-1.21.4" NAMES=2ca8d753e5338f78a44379567b391978ec694c08f681880f81ce76999da8ef51 ;;
    1.21.1)
      MINECRAFT=1.21.1 RELEASE=21 JAVA=21 FABRIC_RANGE='>=1.21 <1.21.2' FORGE_RANGE='[1.21,1.21.2)' FABRIC_LOADER=0.15.11
      PARTS="main config chat bar room spot-1.21.1" NAMES=e8bd6a4c39e235ee2dc73063558610775c72a2572fa0c6b32915b149074012a6 ;;
    1.20.1)
      MINECRAFT=1.20.1 RELEASE=17 JAVA=17 FABRIC_RANGE='>=1.20 <1.20.2' FORGE_RANGE='[1.20,1.20.2)' FABRIC_LOADER=0.14.21 MIXIN=JAVA_17
      PARTS="main chat bar early early-1.19 spot-1.20.1" NAMES=26b60a7dac40e19609cdf095f7124a79ea426d8a84344bc8883c7210f0294799
      SRG="1.20.1-20230612.114412 f46d1050d8bed9046886b90a0d2fb80b4c6b5120fc35d32e5d37498dbe0a6d2a" ;;
    1.19.2)
      MINECRAFT=1.19.2 RELEASE=17 JAVA=17 FABRIC_RANGE='>=1.19.1 <1.19.3' FORGE_RANGE='[1.19.1,1.19.3)' FABRIC_LOADER=0.14.9 MIXIN=JAVA_17
      PARTS="main chat bar early early-1.19 spot-1.19.2" NAMES=0f5dc71d6d24ec0f573953d005a66b0b2e02a85cc0302231e95c5e1a681f2767
      SRG="1.19.2-20220805.130853 fd4cf084b96492de87499b49d1ae5896ef14a3f85b5462d2842d7b193fba9135" ;;
    1.16.5)
      MINECRAFT=1.16.5 RELEASE=17 JAVA=8 FABRIC_RANGE='1.16.5' FORGE_RANGE='[1.16.5,1.17)' FABRIC_LOADER=0.11.3 MIXIN=JAVA_8
      PARTS="main chat early old" NAMES=d2e35bbd6aa35c2fe0880e064ea428cb7e2355010903ebad67e4048348bc25a0
      SRG="1.16.5-20210115.111550 80216a0f4ae79d81a5e11ceccaa97582a1f6a2cf079b7703b88a99a26547b342" LOADER=javafml OLD=1 ;;
    *) echo "Unknown group $1 (26.x 1.21.11 1.21.4 1.21.1 1.20.1 1.19.2 1.16.5)" >&2; exit 1 ;;
  esac
}

minecraft() {
  G=$CACHE/minecraft-$MINECRAFT
  local fabric=- forge=()
  [ -z "$NAMES" ] || fabric=$(fetch "$INTERMEDIARY/$MINECRAFT/intermediary-$MINECRAFT-v2.jar" "$NAMES")
  [ -z "$SRG" ] || forge=("$(fetch "$MCP/${SRG% *}/mcp_config-${SRG% *}.zip" "${SRG#* }")")
  if [ ! -f "$G/server.jar" ]; then
    rm -rf "$G" && java tools/Minecraft.java "$G" $MINECRAFT "$fabric" ${forge[@]+"${forge[@]}"}
    if [ -z "$NAMES" ]; then mv "$G/official.jar" "$G/server.jar"; else rename "$G/official.jar" "$G/part.jar" "$G/names.tiny" official named "$G/lib" --ignoreConflicts && mv "$G/part.jar" "$G/server.jar"; fi
  fi
}

rename() {
  java -jar "$REMAPPER" "$@" | grep -v 'Finished after' || true
}

build() {
  group "$1"
  if [ "$(jdk)" -lt $RELEASE ]; then
    echo "The mod for Minecraft $1 needs JDK $RELEASE (found $(jdk))" >&2
    return 1
  fi
  local W=build/mods/$1 out=build/libs/Veylock-mod-$1-$VERSION.jar
  minecraft
  rm -rf "$W" && mkdir -p "$W"/{src,yaml,shared,mod,jar/veylock,modsrc}
  local libs=$MIXIN_JAR:$(ls "$G"/lib/*.jar 2>/dev/null | tr '\n' ':')
  mkdir -p "$W/src/$P" && cp -r src/main/java/$P/{api,core,common} "$W/src/$P/"
  rm "$W/src/$P"/common/{Text,LogFilter}.java
  [ -z "$OLD" ] || { rm "$W/src/$P/common/Slf4jLogger.java"; cp -r java8/. "$W/src/"; }
  snakeyaml "$W/yaml"
  sed -i 's/org\.yaml\.snakeyaml/com.unknownofc.veylock.lib.snakeyaml/g' $(grep -rl 'org\.yaml\.snakeyaml' "$W/src")
  javac -proc:none -nowarn -Xlint:none --release $RELEASE -encoding UTF-8 -d "$W/shared" $(find "$W/yaml" -name '*.java') 2>&1 | grep -v '^Note:' || true
  javac -proc:none -nowarn --release $RELEASE -encoding UTF-8 -cp "$W/shared:$libs" -d "$W/shared" $(find "$W/src" -name '*.java') 2>&1 | grep -v '^Note:' || true
  for part in $PARTS; do cp -r mods/src/$part/java/. "$W/modsrc/"; done
  local stubs=
  if [ -n "$OLD" ]; then
    mkdir -p "$W/stubs" && javac -nowarn -Xlint:none --release 8 -d "$W/stubs" $(find mods/stubs -name '*.java')
    stubs=$W/stubs:
  fi
  javac -proc:none -nowarn --release $RELEASE -encoding UTF-8 -cp "$stubs$W/shared:$G/server.jar:$libs" -d "$W/mod" $(find "$W/modsrc" -name '*.java') 2>&1 | grep -v '^Note:' || true
  if [ -n "$OLD" ]; then
    cp -r "$W/mod/." "$W/shared/" && jar --create --file "$W/new.jar" -C "$W/shared" .
    java8 "$W/new.jar" "$W/old.jar" "$G/server.jar:$libs"
    rm -rf "$W/shared" "$W/mod" && mkdir -p "$W/shared" "$W/mod/$P"
    (cd "$W/shared" && unzip -q ../old.jar && rm -rf META-INF && mv $P/mod "../mod/$P/")
  fi
  cp -r "$W/shared/." "$W/jar/"
  cp -r mods/src/main/resources/. "$W/jar/"
  { cat mods/config-note.txt; cat src/main/resources/config.yml; } > "$W/jar/veylock/config.yml"
  cp src/main/resources/messages_en.yml "$W/jar/veylock/"
  licenses "$W/jar"
  mixins "$W" com.unknownofc.veylock.mod.mixin > "$W/jar/veylock.mixins.json"
  local fabric=veylock.mixins.json namespace=official
  if [ -n "$NAMES" ]; then
    fabric=veylock.fabric.mixins.json namespace=intermediary
    mixins "$W" com.unknownofc.veylock.fabric.mixin > "$W/jar/$fabric"
    cp "$G/names.tiny" "$W/names.tiny"
    (cd "$W/mod" && find $P/mod -name '*.class' | LC_ALL=C sort | sed 's/\.class$//' | while read -r c; do printf 'c\t%s\t%s\t%s\t%s\n' "$c" "$c" "${c/veylock\/mod/veylock/fabric}" "$c"; done) >> "$W/names.tiny"
    jar --create --file "$W/mod.jar" -C "$W/mod" .
    rename "$W/mod.jar" "$W/fabric.jar" "$W/names.tiny" named intermediary "$W/shared" "$G/server.jar" "$G/lib" "$MIXIN_JAR" --extension=mixin
    (cd "$W/jar" && unzip -q -o ../fabric.jar 'com/*')
  fi
  if [ -n "$SRG" ]; then
    rename "$W/mod.jar" "$W/srg.jar" "$W/names.tiny" named srg "$W/shared" "$G/server.jar" "$G/lib" "$MIXIN_JAR" --extension=mixin
    (cd "$W/jar" && unzip -q -o ../srg.jar 'com/*')
  else
    cp -r "$W/mod/." "$W/jar/"
  fi
  sed -i "s/@FABRIC_MIXINS@/$fabric/; s/@FABRIC_MINECRAFT@/$FABRIC_RANGE/; s/@JAVA@/$JAVA/; s/@FABRIC_LOADER@/$FABRIC_LOADER/; s/@FORGE_MINECRAFT@/$FORGE_RANGE/; s/@FORGE_LOADER@/$LOADER/" "$W"/jar/*.json "$W"/jar/META-INF/*.toml
  printf 'Implementation-Title: Veylock\nImplementation-Version: %s\nImplementation-Vendor: unknown\nMixinConfigs: veylock.mixins.json\nAutomatic-Module-Name: veylock\nFabric-Mapping-Namespace: %s\n' $VERSION $namespace > "$W/manifest.txt"
  mkdir -p build/libs && rm -f "$out"
  jar --create --file "$out" --manifest "$W/manifest.txt" --date=2026-12-28T00:00:00Z -C "$W/jar" .
  echo "Built $out"
}

mixins() {
  printf '{\n  "required": true,\n  "minVersion": "0.8",\n  "package": "%s",\n  "compatibilityLevel": "%s",\n  "server": [\n' "$2" $MIXIN
  (cd "$1/modsrc/$P/mod/mixin" && ls *.java) | sed 's/\.java$//' | LC_ALL=C sort | sed 's/.*/    "&",/' | sed '$ s/,$//'
  printf '  ],\n  "injectors": {\n    "defaultRequire": 1\n  }\n}\n'
}

REMAPPER=$(fetch "$FABRIC/net/fabricmc/tiny-remapper/0.15.0/tiny-remapper-0.15.0-fat.jar" ca93f562ab05daea928c7b89a355188c068d6154c9f7f485e8704dbaf35bfd44)
MIXIN_JAR=$(fetch "$FORGE/org/spongepowered/mixin/0.8.7/mixin-0.8.7.jar" 87aaa7ee080465ed7ea13616679534abcdbfdd636b4752d0eff0a00017e235c0)
[ $# -gt 0 ] || set -- 26.x 1.21.11 1.21.4 1.21.1 1.20.1 1.19.2 1.16.5
for g in "$@"; do build "$g"; done
