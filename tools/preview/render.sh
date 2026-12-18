#!/usr/bin/env bash
# Renders 960x480 design previews using the app's real drawing code on the JVM.
# Requires only a JDK (11+). Output: tools/preview/out/*.png
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT
javac -nowarn -encoding UTF-8 -d "$BUILD" \
  $(find "$ROOT/app/src/main/java/org/echoreborn/display/core" -name '*.java') \
  $(find "$ROOT/tools/preview/src" -name '*.java')
mkdir -p "$ROOT/tools/preview/out"
java -Djava.awt.headless=true -cp "$BUILD" org.echoreborn.preview.RenderPreviews \
  "$ROOT/app/src/main/assets/fonts" "$ROOT/tools/preview/out"
