#!/usr/bin/env bash
# Builds desktop/src/engine.wasm from the shared C++ core with Emscripten (emcc on PATH).
set -euo pipefail
cd "$(dirname "$0")"
CORE=../../core
em++ -O3 -std=c++17 -fno-exceptions -fno-rtti -fno-math-errno -ffp-contract=fast \
  -I"$CORE/include" -I"$CORE/src" \
  -I"$CORE/third_party/signalsmith-linear/include" -I"$CORE/third_party/signalsmith-stretch" \
  bindings.cpp "$CORE/src/engine.cpp" "$CORE/src/fx.cpp" \
  --no-entry -sSTANDALONE_WASM -sALLOW_MEMORY_GROWTH=1 -sINITIAL_MEMORY=33554432 \
  -sSTACK_SIZE=1048576 -sFILESYSTEM=0 -sASSERTIONS=0 \
  -o ../src/engine.wasm
ls -l ../src/engine.wasm
