#!/usr/bin/env bash
# The demonstration of A2 §12.5 on Calgary's Beltline with six plows at 1 s per tick, with the
# JADE Sniffer open on every agent and the orchestrator's property panel shown:
#   startup and DF registration → event opening at the forecast trigger → validated plan →
#   CFPs and exclusive awards (Sniffer) → service passes and refills → black ice on 17 Ave
#   (tick ~107), a stalled bus on 8 St (150), plow-2 breakdown (200), clearance (220) with
#   residual re-planning and re-auction → event outcome, logs and metrics in output/<runId>/.
# Extra options are passed on, e.g. scripts/demo.sh --tick-ms 500 or --dark.
set -euo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate demo "$@"
exec scripts/run.sh --no-dialog --network data/calgary/beltline-district.json \
  --scenario data/calgary/storm-6h.json --fleet data/sample/fleet-6.json \
  --sniffer --inspect orchestrator "$@"
