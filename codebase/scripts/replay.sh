#!/usr/bin/env bash
# Replays a run's events.csv independently and compares it with the final World (T9).
#   scripts/replay.sh output/run-YYYYMMDD-HHMMSS
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
source scripts/env.sh
stamp=target/.build-stamp
if [ ! -f "$stamp" ] || [ -n "$(find src pom.xml -newer "$stamp" -print -quit)" ]; then
  mvn -q -o -DskipTests package || mvn -q -DskipTests package
  touch "$stamp"
fi
exec java -cp "target/classes:target/lib/*:lib/jade.jar" ca.ucalgary.seng696.snowplow.io.LogReplay "$@"
