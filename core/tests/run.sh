#!/usr/bin/env bash
# Builds and runs the engine tests on the host.  ./core/tests/run.sh [--bench]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
core="$here/.."
out="${TMPDIR:-/tmp}/sonata-core-tests"
mkdir -p "$out"
g++ -std=c++17 -O2 -g -Wall -Wextra \
  -I"$core/include" -I"$core/third_party/signalsmith-linear/include" -I"$core/third_party/signalsmith-stretch" \
  "$here/test_engine.cpp" "$core/src/engine.cpp" "$core/src/fx.cpp" -o "$out/test_engine"
"$out/test_engine" "$@"
