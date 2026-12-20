#!/usr/bin/env bash
# Build the arm64 input_mirror daemon and refresh its recorded SHA-256.
# macOS/Linux counterpart of build-input-mirror.ps1.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE_DIR="$ROOT/android/app/src/main/native"
ASSET_DIR="$ROOT/android/app/src/main/assets/input_mirror"
OUTPUT="${OUTPUT_PATH:-$ASSET_DIR/input_mirror}"

SOURCES=()
while IFS= read -r line; do
  SOURCES+=("$line")
done < <(find "$NATIVE_DIR" -maxdepth 1 -name '*.c' | sort)
if [[ ${#SOURCES[@]} -eq 0 ]]; then
  echo "No .c sources found in $NATIVE_DIR" >&2
  exit 1
fi

# Recorded NDK that produced the committed arm64 binary (see docs/TECHNICAL.md).
EXPECTED_NDK_REVISION="28.2.13676358"

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
  if [[ ! -d "$SDK/ndk" ]]; then
    echo "ANDROID_NDK_HOME is not set and no NDK was found under $SDK/ndk" >&2
    exit 1
  fi
  if [[ -d "$SDK/ndk/$EXPECTED_NDK_REVISION" ]]; then
    ANDROID_NDK_HOME="$SDK/ndk/$EXPECTED_NDK_REVISION"
  else
    ANDROID_NDK_HOME="$(ls -d "$SDK/ndk"/* | sort -V | tail -1)"
  fi
  echo "Using NDK $(basename "$ANDROID_NDK_HOME")"
fi

ndk_basename="$(basename "$ANDROID_NDK_HOME")"
if [[ "$ndk_basename" != "$EXPECTED_NDK_REVISION" ]]; then
  echo "warning: NDK is $ndk_basename; committed daemon was built with $EXPECTED_NDK_REVISION (r28c)." >&2
  echo "         Set ANDROID_NDK_HOME to that revision for a matching hash." >&2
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

# Content-only hash of native sources (sorted digests, no paths) so sync checks match across machines.
SOURCES_HASH="$(
  {
    find "$NATIVE_DIR" -maxdepth 1 \( -name '*.c' -o -name '*.h' \) | sort | while read -r f; do
      shasum -a 256 "$f" | awk '{print $1}'
    done
  } | shasum -a 256 | awk '{print tolower($1)}'
)"
printf '%s' "$SOURCES_HASH" > "$OUTPUT.sources.sha256"

echo "Built $OUTPUT"
echo "  sha256 $HASH"
echo "  sources $SOURCES_HASH"
