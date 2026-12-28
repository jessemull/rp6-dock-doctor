#!/usr/bin/env bash
# Build input_mirror with the NDK and compare to the committed binary after stripping the ELF
# .comment section (the only known macOS vs Linux difference). CI runs it on Linux; the review's
# daemon-rebuild gate also runs it on macOS.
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

case "$(uname -s)" in
  Linux) NDK_HOST=linux-x86_64 ;;
  # The NDK ships one macOS toolchain, under this name on both Apple silicon and Intel.
  Darwin) NDK_HOST=darwin-x86_64 ;;
  *)
    echo "This verifier needs a Linux or macOS NDK host; got $(uname -s)." >&2
    exit 2
    ;;
esac

if [[ ! -f "$COMMITTED" ]]; then
  echo "Committed binary missing: $COMMITTED" >&2
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  echo "ANDROID_NDK_HOME must point at NDK r28c (28.2.13676358)." >&2
  exit 1
fi

OBJCOPY="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$NDK_HOST/bin/llvm-objcopy"
if [[ ! -x "$OBJCOPY" ]]; then
  echo "llvm-objcopy not found under $ANDROID_NDK_HOME" >&2
  exit 1
fi

OUTPUT_PATH="$BUILT" "$ROOT/scripts/build-input-mirror.sh" >/dev/null

"$OBJCOPY" --remove-section=.comment "$COMMITTED" "$STRIP_COMMITTED"
"$OBJCOPY" --remove-section=.comment "$BUILT" "$STRIP_BUILT"

if cmp -s "$STRIP_COMMITTED" "$STRIP_BUILT"; then
  echo "NDK build matches committed input_mirror (after stripping .comment)."
else
  echo "NDK build differs from committed input_mirror (after stripping .comment)." >&2
  cmp -l "$STRIP_COMMITTED" "$STRIP_BUILT" | head -20 >&2 || true
  exit 1
fi