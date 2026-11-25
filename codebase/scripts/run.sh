#!/usr/bin/env bash
# Build (if needed) and run the snow-plowing MAS.
#   scripts/run.sh                      Swing monitor + console
#   scripts/run.sh --headless           console, CSV and SQLite only
#   scripts/run.sh --help               all options
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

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
  exec flatpak-spawn --host --directory="$ROOT" "$ROOT/scripts/run.sh" "$@"
fi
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
