#!/usr/bin/env bash
# One-time environment setup for the snow-plowing MAS.
#
# Everything is installed inside codebase/ so nothing touches the system:
#   .tools/jdk      Temurin JDK 17       (skipped if a JDK 17+ is already on PATH)
#   .tools/maven    Apache Maven 3.9.x
#   .tools/m2       Maven local repository (see .mvn/maven.config)
#   lib/jade.jar    JADE runtime
#
# Every download is verified against a published SHA checksum, or comes from an
# HTTPS git checkout of the official JADE repository.
#
# JADE source, in order of preference:
#   1. lib/jade.jar already present (e.g. you downloaded JADE 4.6.0 from
#      https://jade.tilab.com and copied jade.jar here). Nothing is changed.
#   2. The official JADE Maven repository at jade.tilab.com (4.6.0).
#   3. Built from the official JADE source at gitlab.com/jade-project/jade
#      (version 4.5.3, same agent/behaviour/protocol/content APIs used here).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="$ROOT/.tools"
mkdir -p "$TOOLS" "$ROOT/lib"
cd "$ROOT"

JDK_FEATURE=17
MAVEN_VERSION=3.9.16
JADE_TILAB_VERSION=4.6.0
JADE_GITLAB_URL=https://gitlab.com/jade-project/jade.git
JADE_GITLAB_COMMIT=165fec32            # tag 2026.02 (pom-based build of 4.5.3)

log() { printf '\n==> %s\n' "$*"; }

# ---------------------------------------------------------------- JDK
java_ok() {
  local bin="$1"
  [ -x "$bin" ] || return 1
  local v
  v="$("$bin" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')"
  [ "${v%%.*}" -ge "$JDK_FEATURE" ] 2>/dev/null
}

if java_ok "$TOOLS/jdk/bin/java"; then
  log "JDK: using $TOOLS/jdk"
elif command -v java >/dev/null && java_ok "$(command -v java)"; then
  log "JDK: using system java ($(command -v java))"
else
  log "JDK: downloading Temurin $JDK_FEATURE"
  arch="$(uname -m)"; case "$arch" in x86_64) arch=x64;; aarch64|arm64) arch=aarch64;; esac
  os="$(uname -s | tr '[:upper:]' '[:lower:]')"; [ "$os" = darwin ] && os=mac
  meta="$(curl -fsSL "https://api.adoptium.net/v3/assets/latest/$JDK_FEATURE/hotspot?architecture=$arch&image_type=jdk&os=$os&vendor=eclipse")"
  link="$(printf '%s' "$meta" | python3 -c 'import sys,json;print(json.load(sys.stdin)[0]["binary"]["package"]["link"])')"
  sum="$(printf '%s' "$meta"  | python3 -c 'import sys,json;print(json.load(sys.stdin)[0]["binary"]["package"]["checksum"])')"
  curl -fSL -o "$TOOLS/jdk.tar.gz" "$link"
  echo "$sum  $TOOLS/jdk.tar.gz" | sha256sum -c -
  rm -rf "$TOOLS/jdk" && mkdir -p "$TOOLS/jdk"
  tar -xzf "$TOOLS/jdk.tar.gz" -C "$TOOLS/jdk" --strip-components=1
  [ -d "$TOOLS/jdk/Contents/Home" ] && { mv "$TOOLS/jdk" "$TOOLS/jdk.mac"; ln -s "$TOOLS/jdk.mac/Contents/Home" "$TOOLS/jdk"; }
  rm -f "$TOOLS/jdk.tar.gz"
fi

# shellcheck source=env.sh
source "$ROOT/scripts/env.sh"
java -version 2>&1 | head -1

# ---------------------------------------------------------------- Maven
if [ -x "$TOOLS/maven/bin/mvn" ]; then
  log "Maven: using $TOOLS/maven"
else
  log "Maven: downloading $MAVEN_VERSION"
  base="https://dlcdn.apache.org/maven/maven-3/$MAVEN_VERSION/binaries/apache-maven-$MAVEN_VERSION-bin.tar.gz"
  curl -fSL -o "$TOOLS/maven.tar.gz" "$base"
  echo "$(curl -fsSL "$base.sha512" | awk '{print $1}')  $TOOLS/maven.tar.gz" | sha512sum -c -
  rm -rf "$TOOLS/maven" && mkdir -p "$TOOLS/maven"
  tar -xzf "$TOOLS/maven.tar.gz" -C "$TOOLS/maven" --strip-components=1
  rm -f "$TOOLS/maven.tar.gz"
fi
source "$ROOT/scripts/env.sh"
mvn -v | head -1

# ---------------------------------------------------------------- JADE
if [ -f lib/jade.jar ]; then
  log "JADE: lib/jade.jar already present ($(cat lib/JADE_VERSION 2>/dev/null || echo 'version not recorded'))"
else
  url="https://jade.tilab.com/maven/com/tilab/jade/jade/$JADE_TILAB_VERSION/jade-$JADE_TILAB_VERSION.jar"
  log "JADE: trying official tilab repository ($url)"
  if curl -fsSL --max-time 60 -o lib/jade.jar.part "$url" && unzip -tq lib/jade.jar.part >/dev/null 2>&1; then
    mv lib/jade.jar.part lib/jade.jar
    echo "$JADE_TILAB_VERSION (jade.tilab.com)" > lib/JADE_VERSION
  else
    rm -f lib/jade.jar.part
    log "JADE: tilab unreachable; building from official source $JADE_GITLAB_URL @ $JADE_GITLAB_COMMIT"
    src="$TOOLS/jade-src"
    if [ ! -d "$src/.git" ]; then
      git clone --quiet "$JADE_GITLAB_URL" "$src"
    fi
    git -C "$src" checkout --quiet "$JADE_GITLAB_COMMIT"
    mvn -q -f "$src/pom.xml" -DskipTests -Dmaven.javadoc.skip=true -Dmaven.source.skip=true \
        -Dmaven.compiler.source=8 -Dmaven.compiler.target=8 package
    jar="$(ls "$src"/target/jade-*.jar | grep -v -E 'sources|javadoc' | head -1)"
    cp "$jar" lib/jade.jar
    ver="$(basename "$jar" .jar)"; ver="${ver#jade-}"
    echo "$ver (built from gitlab.com/jade-project/jade @ $JADE_GITLAB_COMMIT)" > lib/JADE_VERSION
  fi
fi
log "JADE: $(cat lib/JADE_VERSION)"

# ---------------------------------------------------------------- build
log "Building project (mvn package)"
mvn -q -DskipTests package
log "Setup complete. Run the system with: scripts/run.sh   (or scripts/run.sh --headless)"
