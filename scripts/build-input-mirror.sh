#!/usr/bin/env bash
# Build the arm64 input_mirror daemon and refresh its recorded SHA-256.
# macOS/Linux counterpart of build-input-mirror.ps1.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE_DIR="$ROOT/android/app/src/main/native"
ASSET_DIR="$ROOT/android/app/src/main/assets/input_mirror"
OUTPUT="$ASSET_DIR/input_mirror"

SOURCES=()
while IFS= read -r line; do
  SOURCES+=("$line")
done < <(find "$NATIVE_DIR" -maxdepth 1 -name '*.c' | sort)
if [[ ${#SOURCES[@]} -eq 0 ]]; then
  echo "No .c sources found in $NATIVE_DIR" >&2
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  if [[ ! -d "$SDK/ndk" ]]; then
    echo "ANDROID_NDK_HOME is not set and no NDK was found under $SDK/ndk" >&2
    exit 1
  fi
  ANDROID_NDK_HOME="$(ls -d "$SDK/ndk"/* | sort -V | tail -1)"
  echo "Using NDK $(basename "$ANDROID_NDK_HOME")"
fi

PREBUILT=""
for host in darwin-x86_64 darwin-aarch64 linux-x86_64; do
  candidate="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin/aarch64-linux-android23-clang"
  if [[ -x "$candidate" ]]; then
    PREBUILT="$candidate"
    break
  fi
done
if [[ -z "$PREBUILT" ]]; then
  echo "Could not find aarch64-linux-android23-clang under $ANDROID_NDK_HOME" >&2
  exit 1
fi

mkdir -p "$ASSET_DIR"

CFLAGS=(
  -O3 -Wall -Wextra -Werror -std=c11 -D_GNU_SOURCE
  -D_FORTIFY_SOURCE=2
  -fstack-protector-strong
  -fPIE
  -Wl,-pie
  -Wl,-z,relro
  -Wl,-z,now
  -Wl,-z,noexecstack
)

"$PREBUILT" "${CFLAGS[@]}" "${SOURCES[@]}" -o "$OUTPUT"

HASH="$(shasum -a 256 "$OUTPUT" | awk '{print tolower($1)}')"
printf '%s' "$HASH" > "$OUTPUT.sha256"

echo "Built $OUTPUT"
echo "  sha256 $HASH"
