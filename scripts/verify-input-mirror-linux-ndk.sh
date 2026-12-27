#!/usr/bin/env bash
# Build input_mirror with the Linux NDK and compare to the committed binary after
# stripping the ELF .comment section (the only known macOS vs Linux difference).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
COMMITTED="$ROOT/android/app/src/main/assets/input_mirror/input_mirror"
BUILT="$(mktemp)"
STRIP_COMMITTED="$(mktemp)"
STRIP_BUILT="$(mktemp)"
cleanup() {
  # The build script writes the two hash files beside its output.
  rm -f "$BUILT" "$BUILT.sha256" "$BUILT.sources.sha256" "$STRIP_COMMITTED" "$STRIP_BUILT"
}
trap cleanup EXIT

if [[ "$(uname -s)" != Linux ]]; then
  echo "This verifier expects a Linux NDK host (CI); got $(uname -s)." >&2
  exit 2
fi

if [[ ! -f "$COMMITTED" ]]; then
  echo "Committed binary missing: $COMMITTED" >&2
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  echo "ANDROID_NDK_HOME must point at NDK r28c (28.2.13676358)." >&2
  exit 1
fi

OBJCOPY=""
for host in linux-x86_64; do
  candidate="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin/llvm-objcopy"
  if [[ -x "$candidate" ]]; then
    OBJCOPY="$candidate"
    break
  fi
done
if [[ -z "$OBJCOPY" ]]; then
  echo "llvm-objcopy not found under $ANDROID_NDK_HOME" >&2
  exit 1
fi

OUTPUT_PATH="$BUILT" "$ROOT/scripts/build-input-mirror.sh" >/dev/null

"$OBJCOPY" --remove-section=.comment "$COMMITTED" "$STRIP_COMMITTED"
"$OBJCOPY" --remove-section=.comment "$BUILT" "$STRIP_BUILT"

if cmp -s "$STRIP_COMMITTED" "$STRIP_BUILT"; then
  echo "Linux NDK build matches committed input_mirror (after stripping .comment)."
else
  echo "Linux NDK build differs from committed input_mirror (after stripping .comment)." >&2
  cmp -l "$STRIP_COMMITTED" "$STRIP_BUILT" | head -20 >&2 || true
  exit 1
fi