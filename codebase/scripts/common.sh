# Shared by the scripts in this folder (sourced, not run). Linux, macOS and WSL.
# On Git Bash / MSYS / Cygwin (Windows) the scripts hand over to scripts/snowplow.ps1.

SNOW_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$SNOW_ROOT"

snow_die() {
  printf '\nERROR: %s\n' "$*" >&2
  printf 'See GET_STARTED.md, section "Troubleshooting".\n' >&2
  exit 1
}

# On Windows shells (Git Bash, MSYS2, Cygwin) run the PowerShell implementation instead:
#   snow_windows_delegate <command> "$@"
snow_windows_delegate() {
  case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*)
      local ps
      ps="$(cygpath -w "$SNOW_ROOT/scripts/snowplow.ps1" 2>/dev/null || echo "$SNOW_ROOT/scripts/snowplow.ps1")"
      exec powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$ps" "$@"
      ;;
  esac
}

# Major version of a java binary (0 when missing or unreadable): 17 for "17.0.12", 8 for "1.8.0".
snow_java_major() {
  local bin="${1:-java}" v
  v="$("$bin" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')" || v=""
  case "$v" in
    1.*) v="${v#1.}" ;;
  esac
  v="${v%%[.+-]*}"
  case "$v" in
    ''|*[!0-9]*) echo 0 ;;
    *) echo "$v" ;;
  esac
}

# Runs scripts/setup.sh when the JDK 17+, Maven or JADE is missing, then puts them on PATH.
snow_ensure_setup() {
  # shellcheck source=env.sh
  source "$SNOW_ROOT/scripts/env.sh"
  if [ ! -f lib/jade.jar ] || ! command -v mvn >/dev/null 2>&1 \
     || [ "$(snow_java_major java 2>/dev/null)" -lt 17 ] 2>/dev/null; then
    echo "First run: installing JDK 17, Maven and JADE into .tools/ (scripts/setup.sh)..." >&2
    "$SNOW_ROOT/scripts/setup.sh" || snow_die "setup did not finish"
    source "$SNOW_ROOT/scripts/env.sh"
  fi
}

# Rebuilds when any source file or the pom is newer than the last build.
snow_ensure_built() {
  local stamp=target/.build-stamp
  if [ ! -f "$stamp" ] || [ ! -d target/lib ] || [ -n "$(find src pom.xml -newer "$stamp" -print -quit)" ]; then
    echo "Building (Maven)..." >&2
    if ! mvn -q -o -DskipTests package >/dev/null 2>&1; then
      mvn -q -DskipTests package || snow_die "the build failed (Maven output above)"
    fi
    touch "$stamp"
  fi
}

# Runs a main class on the project classpath (replaces this shell).
snow_exec_java() {
  local main="$1"
  shift
  local opts=(-Dfile.encoding=UTF-8)
  if [ "$(uname -s)" = Darwin ]; then
    opts+=("-Xdock:name=Snow Plowing MAS" -Dapple.awt.application.name="Snow Plowing MAS")
  fi
  exec java "${opts[@]}" -cp "target/classes:target/lib/*:lib/jade.jar" "$main" "$@"
}
