#!/usr/bin/env bash
# Run clang-tidy on the input_mirror native sources (Linux headers required).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE="$ROOT/android/app/src/main/native"
TIDY="${CLANG_TIDY:-clang-tidy}"

if ! command -v "$TIDY" >/dev/null 2>&1; then
  echo "clang-tidy not found (set CLANG_TIDY)" >&2
  exit 1
fi
if [[ ! -f /usr/include/linux/input.h ]]; then
  echo "linux/input.h not found; run on Linux or inside the CI/gcc image." >&2
  exit 2
fi

CFLAGS=(
  -std=c11
  -D_GNU_SOURCE
  -D_FORTIFY_SOURCE=2
  -fPIE
  -I"$NATIVE"
)

status=0
for src in "$NATIVE"/*.c; do
  echo "clang-tidy: $(basename "$src")"
  # Without --warnings-as-errors clang-tidy exits 0 however many checks fire.
  if ! "$TIDY" -p "$ROOT/build/clang-tidy" --config-file="$NATIVE/.clang-tidy" --warnings-as-errors='*' \
    "$src" -- "${CFLAGS[@]}"; then
    status=1
  fi
done
exit "$status"