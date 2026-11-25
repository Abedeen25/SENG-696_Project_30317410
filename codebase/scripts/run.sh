#!/usr/bin/env bash
# Build (if needed) and run the snow-plowing MAS.
#   scripts/run.sh                      Swing monitor + console
#   scripts/run.sh --headless           console, CSV and SQLite only
#   scripts/run.sh --help               all options
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
source scripts/env.sh

if [ ! -f lib/jade.jar ] || ! command -v mvn >/dev/null || ! command -v java >/dev/null; then
  echo "Environment not set up yet; running scripts/setup.sh first." >&2
  scripts/setup.sh
fi

# Rebuild when any source, resource or the pom is newer than the last build.
stamp=target/.build-stamp
if [ ! -f "$stamp" ] || [ -n "$(find src pom.xml -newer "$stamp" -print -quit)" ]; then
  mvn -q -o -DskipTests package || mvn -q -DskipTests package
  touch "$stamp"
fi

exec java -cp "target/classes:target/lib/*:lib/jade.jar" ca.ucalgary.seng696.snowplow.bootstrap.Main "$@"
