#!/usr/bin/env bash
# Runs the A2 §12.2 experiment matrix (adaptive vs fixed, 3 and 6 plows, storm and calm control).
#   scripts/experiments.sh                      default matrix on the sample grid
#   scripts/experiments.sh --network data/calgary/beltline-district.json --storm data/calgary/storm-6h.json --calm data/calgary/calm-6h.json --out output/experiments-district
set -euo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate experiments "$@"
snow_ensure_setup
snow_ensure_built
snow_exec_java ca.ucalgary.seng696.snowplow.simulation.ExperimentRunner "$@"
