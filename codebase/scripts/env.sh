# Source this file to put the project's local JDK and Maven on PATH:
#   source scripts/env.sh
_SNOW_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
if [ -x "$_SNOW_ROOT/.tools/jdk/bin/java" ]; then
  export JAVA_HOME="$_SNOW_ROOT/.tools/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
if [ -x "$_SNOW_ROOT/.tools/maven/bin/mvn" ]; then
  export PATH="$_SNOW_ROOT/.tools/maven/bin:$PATH"
fi
unset _SNOW_ROOT
