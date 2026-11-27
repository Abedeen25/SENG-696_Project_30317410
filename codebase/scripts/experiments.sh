#!/usr/bin/env bash
# Runs the A2 §12.2 experiment matrix (adaptive vs fixed, 3 and 6 plows, storm and calm control).
#   scripts/experiments.sh                      default matrix on the sample grid
#   scripts/experiments.sh --network data/calgary/beltline-district.json --storm data/calgary/storm-6h.json --calm data/calgary/calm-6h.json --out output/experiments-district
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
source scripts/env.sh
stamp=target/.build-stamp
if [ ! -f "$stamp" ] || [ -n "$(find src pom.xml -newer "$stamp" -print -quit)" ]; then
  mvn -q -o -DskipTests package || mvn -q -DskipTests package
  touch "$stamp"
fi
exec java -cp "target/classes:target/lib/*:lib/jade.jar" ca.ucalgary.seng696.snowplow.simulation.ExperimentRunner "$@"
