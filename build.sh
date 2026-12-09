#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

SRC_DIR="src/main/java"
OUT_DIR="build/classes"

mkdir -p "$OUT_DIR"
find "$SRC_DIR" -name '*.java' -print0 | xargs -0 javac -d "$OUT_DIR"

echo "Build complete: $OUT_DIR"
