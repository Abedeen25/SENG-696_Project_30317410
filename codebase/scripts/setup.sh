#!/usr/bin/env bash
# One-time environment setup for the snow-plowing MAS (Linux, macOS, WSL).
# Windows: use scripts\setup.cmd (from Git Bash this script hands over to it automatically).
#
# Everything is installed inside codebase/ so nothing touches the system and no admin rights
# are needed:
#   .tools/jdk      Temurin JDK 17       (skipped if a JDK 17+ is already on PATH)
#   .tools/maven    Apache Maven 3.9.x   (skipped if already there)
#   .tools/m2       Maven local repository (see .mvn/maven.config)
#   lib/jade.jar    JADE runtime
# Then the project is built once. Running it again skips every step that is already done.
#
# Every download is verified against a published SHA checksum (JDK, Maven), or comes over
# HTTPS from the official JADE repository.
#
# JADE source, in order of preference:
#   1. lib/jade.jar already present (e.g. you downloaded JADE 4.6.0 from
#      https://jade.tilab.com and copied jade.jar here). Nothing is changed.
#   2. The official JADE Maven repository at jade.tilab.com (4.6.0).
#   3. Built from the official JADE source at gitlab.com/jade-project/jade
#      (version 4.5.3, same agent/behaviour/protocol/content APIs used here), downloaded as a
#      source archive (no git needed), or with git when the archive is unavailable.
set -euo pipefail

# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate setup "$@"

ROOT="$SNOW_ROOT"
TOOLS="$ROOT/.tools"
mkdir -p "$TOOLS" "$ROOT/lib"

JDK_FEATURE=17
MAVEN_VERSION=3.9.16
JADE_TILAB_VERSION=4.6.0
JADE_GITLAB=https://gitlab.com/jade-project/jade
JADE_GITLAB_COMMIT=165fec32            # tag 2026.02 (pom-based build of 4.5.3)

STEP="checking prerequisites"
trap 'printf "\nSetup stopped while %s.\nFix the problem above and run scripts/setup.sh again: finished steps are skipped.\nSee GET_STARTED.md, section \"Troubleshooting\".\n" "$STEP" >&2' ERR

log() { printf '\n==> %s\n' "$*"; }

fetch() { # URL FILE
  curl -fSL --retry 3 --retry-delay 2 --connect-timeout 30 -o "$2" "$1"
}

check_sum() { # ALGO(256|512) EXPECTED FILE
  local algo="$1" want="$2" file="$3" got
  if command -v "sha${algo}sum" >/dev/null 2>&1; then
    got="$("sha${algo}sum" "$file" | awk '{print $1}')"
  elif command -v shasum >/dev/null 2>&1; then
    got="$(shasum -a "$algo" "$file" | awk '{print $1}')"
  elif command -v openssl >/dev/null 2>&1; then
    got="$(openssl dgst "-sha$algo" "$file" | awk '{print $NF}')"
  else
    echo "No SHA-$algo tool (sha${algo}sum, shasum or openssl) to verify $file" >&2
    return 1
  fi
  if [ "$got" != "$want" ]; then
    echo "Checksum mismatch for $file (expected $want, got $got): download corrupted or tampered with." >&2
    rm -f "$file"
    return 1
  fi
  echo "    checksum OK (SHA-$algo)"
}

zip_ok() { # FILE: a readable jar/zip?
  if command -v unzip >/dev/null 2>&1; then
    unzip -tq "$1" >/dev/null 2>&1
  elif command -v jar >/dev/null 2>&1; then
    jar tf "$1" >/dev/null 2>&1
  else
    [ "$(wc -c <"$1")" -gt 1000000 ]
  fi
}

# ---------------------------------------------------------------- prerequisites
missing=()
for tool in curl tar gzip; do
  command -v "$tool" >/dev/null 2>&1 || missing+=("$tool")
done
if [ ${#missing[@]} -gt 0 ]; then
  echo "Missing tools: ${missing[*]}" >&2
  echo "Install them first, e.g.  sudo apt install ${missing[*]}   (Debian/Ubuntu)" >&2
  echo "                          sudo dnf install ${missing[*]}   (Fedora)" >&2
  false
fi

# ---------------------------------------------------------------- JDK
STEP="installing the JDK"
if [ "$(snow_java_major "$TOOLS/jdk/bin/java")" -ge "$JDK_FEATURE" ]; then
  log "JDK: using $TOOLS/jdk"
elif command -v java >/dev/null 2>&1 && [ "$(snow_java_major java)" -ge "$JDK_FEATURE" ]; then
  log "JDK: using system java ($(command -v java), version $(snow_java_major java))"
else
  log "JDK: downloading Eclipse Temurin $JDK_FEATURE (about 190 MB)"
  case "$(uname -m)" in
    x86_64|amd64) arch=x64 ;;
    aarch64|arm64) arch=aarch64 ;;
    *) echo "Unsupported CPU architecture $(uname -m): install a JDK 17 yourself and run this script again." >&2; false ;;
  esac
  case "$(uname -s)" in
    Linux) os=linux; ldd --version 2>&1 | grep -qi musl && os=alpine-linux ;;
    Darwin) os=mac ;;
    *) echo "Unsupported OS $(uname -s): install a JDK 17 yourself and run this script again." >&2; false ;;
  esac
  meta="$(curl -fsSL --retry 3 "https://api.adoptium.net/v3/assets/latest/$JDK_FEATURE/hotspot?architecture=$arch&image_type=jdk&os=$os&vendor=eclipse")"
  link="$(printf '%s' "$meta" | grep -o '"link"[[:space:]]*:[[:space:]]*"[^"]*\.tar\.gz"' | head -1 | sed 's/.*"\(https[^"]*\)"$/\1/')"
  [ -n "$link" ] || { echo "Could not find a JDK download for $os/$arch in the Adoptium API reply." >&2; false; }
  sum="$(curl -fsSL --retry 3 "$link.sha256.txt" | awk '{print $1}')"
  fetch "$link" "$TOOLS/jdk.tar.gz"
  check_sum 256 "$sum" "$TOOLS/jdk.tar.gz"
  rm -rf "$TOOLS/jdk" "$TOOLS/jdk.mac" && mkdir -p "$TOOLS/jdk"
  tar -xzf "$TOOLS/jdk.tar.gz" -C "$TOOLS/jdk" --strip-components=1
  if [ -d "$TOOLS/jdk/Contents/Home" ]; then # macOS bundle layout
    mv "$TOOLS/jdk" "$TOOLS/jdk.mac"
    ln -s "$TOOLS/jdk.mac/Contents/Home" "$TOOLS/jdk"
  fi
  rm -f "$TOOLS/jdk.tar.gz"
fi

# shellcheck source=env.sh
source "$ROOT/scripts/env.sh"
java -version 2>&1 | head -1

# ---------------------------------------------------------------- Maven
STEP="installing Maven"
if [ -x "$TOOLS/maven/bin/mvn" ]; then
  log "Maven: using $TOOLS/maven"
else
  log "Maven: downloading $MAVEN_VERSION (about 9 MB)"
  file="apache-maven-$MAVEN_VERSION-bin.tar.gz"
  ok=false
  for base in "https://dlcdn.apache.org/maven/maven-3/$MAVEN_VERSION/binaries" \
              "https://archive.apache.org/dist/maven/maven-3/$MAVEN_VERSION/binaries"; do
    if fetch "$base/$file" "$TOOLS/maven.tar.gz" 2>/dev/null; then
      sum="$(curl -fsSL --retry 3 "$base/$file.sha512" | awk '{print $1}')"
      check_sum 512 "$sum" "$TOOLS/maven.tar.gz"
      ok=true
      break
    fi
  done
  $ok || { echo "Could not download Maven $MAVEN_VERSION from the Apache mirrors." >&2; false; }
  rm -rf "$TOOLS/maven" && mkdir -p "$TOOLS/maven"
  tar -xzf "$TOOLS/maven.tar.gz" -C "$TOOLS/maven" --strip-components=1
  rm -f "$TOOLS/maven.tar.gz"
fi
source "$ROOT/scripts/env.sh"
mvn -v | head -1

# ---------------------------------------------------------------- JADE
STEP="installing JADE"
if [ -f lib/jade.jar ]; then
  log "JADE: lib/jade.jar already present ($(cat lib/JADE_VERSION 2>/dev/null || echo 'version not recorded'))"
else
  url="https://jade.tilab.com/maven/com/tilab/jade/jade/$JADE_TILAB_VERSION/jade-$JADE_TILAB_VERSION.jar"
  log "JADE: trying the official tilab repository"
  if curl -fsSL --max-time 60 -o lib/jade.jar.part "$url" 2>/dev/null && zip_ok lib/jade.jar.part; then
    mv lib/jade.jar.part lib/jade.jar
    echo "$JADE_TILAB_VERSION (jade.tilab.com)" > lib/JADE_VERSION
  else
    rm -f lib/jade.jar.part
    log "JADE: tilab unreachable; building from the official source ($JADE_GITLAB @ $JADE_GITLAB_COMMIT)"
    src="$TOOLS/jade-src"
    if [ ! -f "$src/pom.xml" ]; then
      rm -rf "$src"
      if fetch "$JADE_GITLAB/-/archive/$JADE_GITLAB_COMMIT/jade-$JADE_GITLAB_COMMIT.tar.gz" "$TOOLS/jade-src.tar.gz"; then
        mkdir -p "$src"
        tar -xzf "$TOOLS/jade-src.tar.gz" -C "$src" --strip-components=1
        rm -f "$TOOLS/jade-src.tar.gz"
      elif command -v git >/dev/null 2>&1; then
        git clone --quiet "$JADE_GITLAB.git" "$src"
        git -C "$src" checkout --quiet "$JADE_GITLAB_COMMIT"
      else
        echo "Cannot download the JADE source. Download jade.jar (4.x) from https://jade.tilab.com and copy it to lib/jade.jar." >&2
        false
      fi
    fi
    echo "    compiling JADE (about a minute)"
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
STEP="building the project"
log "Building the project (the first build downloads the libraries, about 40 MB)"
mvn -q -DskipTests package
touch target/.build-stamp

trap - ERR
log "Setup complete."
cat <<'EOF'
    Start the system:        scripts/run.sh
    Guided demonstration:    scripts/demo.sh
    Check the installation:  scripts/doctor.sh
    Run the tests:           scripts/test.sh
EOF
