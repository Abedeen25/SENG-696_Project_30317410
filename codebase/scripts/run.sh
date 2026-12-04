#!/usr/bin/env bash
# Start the snow-plowing MAS (Linux, macOS, WSL; on Windows use scripts\run.cmd).
# Sets up the JDK, Maven and JADE on first use and rebuilds when the sources changed.
#   scripts/run.sh                      splash, start dialog, then the monitor window
#   scripts/run.sh --headless           console, CSV and SQLite only
#   scripts/run.sh --help               all options
set -euo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate run "$@"

# The monitor window needs a display. A terminal inside a Flatpak sandbox (e.g. VS Code
# installed from Flathub) has none, so relaunch this script on the host desktop instead.
# Set SNOWPLOW_NO_HOST_RELAUNCH=1 to disable this.
wants_window=true
for arg in "$@"; do
  case "$arg" in --headless|--help|-h) wants_window=false ;; esac
done
if $wants_window && [ -z "${DISPLAY:-}" ] && [ -f /.flatpak-info ] \
   && [ -z "${SNOWPLOW_NO_HOST_RELAUNCH:-}" ] && command -v flatpak-spawn >/dev/null; then
  echo "No display inside the Flatpak sandbox: relaunching on the host desktop (flatpak-spawn --host)." >&2
  exec flatpak-spawn --host --directory="$SNOW_ROOT" "$SNOW_ROOT/scripts/run.sh" "$@"
fi
if $wants_window && [ "$(uname -s)" = Linux ] && [ -z "${DISPLAY:-}" ] && [ -z "${WAYLAND_DISPLAY:-}" ]; then
  echo "No graphical display found: the run continues in the console (add --headless to skip this check)." >&2
fi

snow_ensure_setup
snow_ensure_built
snow_exec_java ca.ucalgary.seng696.snowplow.bootstrap.Main "$@"
