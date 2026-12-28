CENTRAL=${MAVEN_CENTRAL:-https://repo1.maven.org/maven2}
PAPER=https://repo.papermc.io/repository/maven-public
FABRIC=https://maven.fabricmc.net
FORGE=https://maven.minecraftforge.net
CACHE=${VEYLOCK_CACHE:-$PWD/.cache}
mkdir -p "$CACHE"

fetch() {
  local file="$CACHE/${3:-$(basename "$1")}"
  if [ ! -f "$file" ]; then
    curl -fsSL --retry 3 -o "$file.part" "$1" || { echo "Download failed: $1" >&2; return 1; }
    echo "$2  $file.part" | sha256sum -c --quiet - || { rm -f "$file.part"; echo "Wrong checksum: $1" >&2; return 1; }
    mv "$file.part" "$file"
  fi
  echo "$file"
}

snakeyaml() {
  local sources
  sources=$(fetch "$CENTRAL/org/yaml/snakeyaml/2.5/snakeyaml-2.5-sources.jar" 7a7d307ca9fe1663219a60045a8e5a113a69331566f9ebbe1d3b12c6781909ac)
  (cd "$1" && unzip -q -o "$sources" 'org/*' && mkdir -p com/unknownofc/veylock/lib && mv org/yaml/snakeyaml com/unknownofc/veylock/lib/snakeyaml && rm -r org)
  grep -rl 'org\.yaml\.snakeyaml' "$1" --include=*.java | xargs sed -i 's/org\.yaml\.snakeyaml/com.unknownofc.veylock.lib.snakeyaml/g'
}

jdk() {
  javac -version 2>&1 | grep -o '[0-9][0-9]*' | head -n 1
}

java8() {
  local tool middle="${2%.jar}-middle.jar"
  if [ "$(jdk)" -lt 17 ] || [ "$(jdk)" -gt 24 ]; then
    echo "The conversion to Java 8 needs JDK 21 (found $(jdk))" >&2
    return 1
  fi
  tool=$(fetch "$CENTRAL/xyz/wagyourtail/jvmdowngrader/jvmdowngrader/1.3.3/jvmdowngrader-1.3.3-all.jar" 1feb7178b6c62bb3ae56d0677729a09bfd70d734dd012459d07d0411c2ecde12)
  java -jar "$tool" -c 52 -l WARN downgrade -t "$1" "$middle" -cp "$3"
  java -jar "$tool" -c 52 -l WARN shade -p com/unknownofc/veylock/lib/java/ -t "$middle" "$2"
  rm -rf "$middle" .jvmdg
}

licenses() {
  mkdir -p "$1/META-INF/licenses"
  cp LICENSE "$1/META-INF/LICENSE"
  cp licenses/* "$1/META-INF/licenses/"
}
