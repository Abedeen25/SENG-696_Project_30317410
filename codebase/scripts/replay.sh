#!/usr/bin/env bash
# Replays a run's events.csv independently and compares it with the final World (T9).
#   scripts/replay.sh output/run-YYYYMMDD-HHMMSS
set -euo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate replay "$@"
snow_ensure_setup
snow_ensure_built
snow_exec_java ca.ucalgary.seng696.snowplow.io.LogReplay "$@"
