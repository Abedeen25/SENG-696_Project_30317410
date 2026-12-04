#!/usr/bin/env bash
# Runs the automated tests (JUnit 5, a few minutes; the JADE tests start a real platform).
#   scripts/test.sh                            all tests
#   scripts/test.sh -Dtest=CommandParserTest   one test class
set -euo pipefail
# shellcheck source=common.sh
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
snow_windows_delegate test "$@"
snow_ensure_setup
if ! mvn -o test "$@"; then
  echo "Retrying with downloads allowed, in case a test library is missing from .tools/m2..." >&2
  mvn test "$@"
fi
