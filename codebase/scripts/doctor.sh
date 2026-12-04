#!/usr/bin/env bash
# Checks the installation and explains how to fix anything missing. Changes nothing.
#   scripts/doctor.sh
set -uo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate doctor "$@"
# shellcheck source=env.sh
source "$SNOW_ROOT/scripts/env.sh"

fails=0
ok()   { printf '  [ ok ]  %s\n' "$*"; }
warn() { printf '  [warn]  %s\n' "$*"; }
bad()  { printf '  [FAIL]  %s\n' "$*"; fails=$((fails + 1)); }

echo "Snow Plowing MAS: installation check ($SNOW_ROOT)"
echo "  system: $(uname -s) $(uname -m)"

if command -v java >/dev/null 2>&1; then
  major="$(snow_java_major java)"
  if [ "$major" -ge 17 ]; then
    ok "Java $major ($(command -v java))"
  else
    bad "Java $major is too old (17 or newer needed): run scripts/setup.sh to install JDK 17 into .tools/"
  fi
else
  bad "Java not found: run scripts/setup.sh (installs JDK 17 into .tools/)"
fi

if command -v mvn >/dev/null 2>&1; then
  ok "$(mvn -v 2>/dev/null | head -1)"
else
  bad "Maven not found: run scripts/setup.sh"
fi

if [ -f lib/jade.jar ]; then
  ok "JADE $(cat lib/JADE_VERSION 2>/dev/null || echo '(version not recorded)')"
else
  bad "lib/jade.jar missing: run scripts/setup.sh"
fi

if [ -d target/classes ] && [ -d target/lib ]; then
  if [ -f target/.build-stamp ] && [ -z "$(find src pom.xml -newer target/.build-stamp -print -quit)" ]; then
    ok "build is up to date"
  else
    warn "sources changed since the last build: scripts/run.sh rebuilds automatically"
  fi
else
  warn "not built yet: scripts/run.sh (or scripts/setup.sh) builds it"
fi

before=$fails
for f in config/run.properties data/calgary/beltline-district.json data/calgary/storm-6h.json data/sample/fleet-6.json; do
  [ -f "$f" ] || bad "missing input file $f (incomplete checkout?)"
done
[ "$fails" -eq "$before" ] && ok "configuration and sample inputs present"

mkdir -p output 2>/dev/null
if [ -w output ]; then
  ok "output/ is writable"
else
  bad "cannot write to output/: check the folder permissions"
fi

if (exec 3<>/dev/tcp/127.0.0.1/1099) 2>/dev/null; then
  warn "port 1099 is in use (another run still open?): close it or start with --port 1199"
else
  ok "JADE port 1099 is free"
fi

case "$(uname -s)" in
  Linux)
    if [ -n "${DISPLAY:-}" ] || [ -n "${WAYLAND_DISPLAY:-}" ]; then
      if [ -z "${DISPLAY:-}" ] && [ -f /.flatpak-info ]; then
        warn "Flatpak sandbox without X11: scripts/run.sh relaunches on the host desktop"
      else
        ok "graphical display available"
      fi
    else
      warn "no graphical display: the window cannot open; use --headless (console, CSV, SQLite)"
    fi
    ;;
  Darwin) ok "macOS desktop" ;;
esac

echo
if [ "$fails" -eq 0 ]; then
  echo "Everything needed is in place. Start with: scripts/run.sh"
else
  echo "$fails problem(s) found. See GET_STARTED.md, section \"Troubleshooting\"."
  exit 1
fi
