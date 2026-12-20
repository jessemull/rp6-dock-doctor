#!/usr/bin/env bash
# Compile input_mirror for CodeQL C/C++ extraction (Linux host, same flags as the arm64 ship build minus the target triple).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE="$ROOT/android/app/src/main/native"
OUT_DIR="$ROOT/build/codeql-native"
mkdir -p "$OUT_DIR"

mapfile -t SOURCES < <(find "$NATIVE" -maxdepth 1 -name '*.c' | sort)
if [[ ${#SOURCES[@]} -eq 0 ]]; then
  echo "No native .c sources under $NATIVE" >&2
  exit 1
fi

CFLAGS=(
  -std=c11
  -D_GNU_SOURCE
  -D_FORTIFY_SOURCE=2
  -fstack-protector-strong
  -fPIE
  -O1
  -g
  -I"$NATIVE"
)
LDFLAGS=(-pie -Wl,-z,relro -Wl,-z,now -Wl,-z,noexecstack)

compile() {
  local -a cmd=(clang "${CFLAGS[@]}" "$@")
  if [[ -n "${CODEQL_RUNNER:-}" ]]; then
    "$CODEQL_RUNNER" "${cmd[@]}"
  else
    "${cmd[@]}"
  fi
}

objects=()
for src in "${SOURCES[@]}"; do
  obj="$OUT_DIR/$(basename "$src" .c).o"
  compile -c "$src" -o "$obj"
  objects+=("$obj")
done
compile "${objects[@]}" "${LDFLAGS[@]}" -o "$OUT_DIR/input_mirror_host"