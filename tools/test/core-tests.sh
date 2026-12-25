#!/usr/bin/env bash
# Runs the unit tests with a JDK alone: no Android SDK, no Gradle. They cover
# everything in core/, which is most of the app, in about 15 seconds.
#
#   tools/test/core-tests.sh                                   all of them
#   tools/test/core-tests.sh core.ui.EverydayTest              one or more classes
#   SEEDS=600 tools/test/core-tests.sh core.ui.RandomUseTest   900,000 random steps
#
# JUnit comes from $JUNIT_LIB, or an earlier Gradle or Maven download, or Maven Central.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LIB="${JUNIT_LIB:-${XDG_CACHE_HOME:-$HOME/.cache}/echo-reborn-tests}"
CENTRAL="${MAVEN_CENTRAL:-https://repo1.maven.org/maven2}"
BUILD="$(mktemp -d)"; trap 'rm -rf "$BUILD"' EXIT

jar() { # file, path on Maven Central, SHA-256
  if [ ! -f "$LIB/$1" ]; then
    mkdir -p "$LIB"
    local have; have="$(find "$HOME/.gradle" "$HOME/.m2" -name "$1" 2>/dev/null | head -1 || true)"
    if [ -n "$have" ]; then cp "$have" "$LIB/$1"; else curl -fsSL "$CENTRAL/$2/$1" -o "$LIB/$1"; fi
  fi
  echo "$3  $LIB/$1" | sha256sum -c --quiet - || { rm -f "$LIB/$1"; echo "$1 is not the expected file; removed" >&2; exit 1; }
}
jar junit-4.13.2.jar junit/junit/4.13.2 8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3
jar hamcrest-core-1.3.jar org/hamcrest/hamcrest-core/1.3 66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9

javac -nowarn -encoding UTF-8 -d "$BUILD" -cp "$LIB/*" \
  $(find "$ROOT/app/src/main/java/org/echoreborn/display/core" "$ROOT/app/src/test/java" -name '*.java')
if [ $# -gt 0 ]; then tests=(); for t in "$@"; do tests+=("org.echoreborn.display.${t#org.echoreborn.display.}"); done
else mapfile -t tests < <(cd "$ROOT/app/src/test/java" && find . -name '*Test.java' | sed 's|^\./||;s|/|.|g;s|\.java$||' | sort); fi
java ${SEEDS:+-Dseeds=$SEEDS} -Dfile.encoding=UTF-8 \
  -cp "$BUILD:$ROOT/app/src/test/resources:$ROOT/app/src/main/resources:$LIB/*" org.junit.runner.JUnitCore "${tests[@]}"
