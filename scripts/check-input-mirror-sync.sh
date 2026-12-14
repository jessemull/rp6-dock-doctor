#!/usr/bin/env bash
# Verify the committed daemon binary matches its sources.
# macOS/Linux counterpart of check-input-mirror-sync.ps1.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NATIVE_DIR="$ROOT/android/app/src/main/native"
BINARY="$ROOT/android/app/src/main/assets/input_mirror/input_mirror"
HASH_FILE="$BINARY.sha256"
SOURCES_HASH_FILE="$BINARY.sources.sha256"

problems=()

if [[ ! -f "$BINARY" ]]; then
  problems+=("the daemon binary is missing: $BINARY")
elif [[ ! -f "$HASH_FILE" ]]; then
  problems+=("no recorded hash beside the binary. Run scripts/build-input-mirror.sh.")
else
  recorded="$(tr -d '[:space:]' < "$HASH_FILE" | tr '[:upper:]' '[:lower:]')"
  actual="$(shasum -a 256 "$BINARY" | awk '{print tolower($1)}')"
  if [[ "$recorded" != "$actual" ]]; then
    problems+=("the binary does not match its recorded hash."$'\n'"    recorded $recorded"$'\n'"    actual   $actual")
  fi
fi

# Content-only digest (sorted file hashes, no paths) so macOS/Linux/Windows and absolute/relative
# checkouts agree. Matches scripts/build-input-mirror.sh|.ps1.
actual_sources="$(
  {
    find "$NATIVE_DIR" -maxdepth 1 \( -name '*.c' -o -name '*.h' \) | sort | while read -r f; do
      shasum -a 256 "$f" | awk '{print $1}'
    done
  } | shasum -a 256 | awk '{print tolower($1)}'
)"
if [[ -f "$SOURCES_HASH_FILE" ]]; then
  recorded_sources="$(tr -d '[:space:]' < "$SOURCES_HASH_FILE" | tr '[:upper:]' '[:lower:]')"
  if [[ "$recorded_sources" != "$actual_sources" ]]; then
    problems+=("native sources do not match the recorded sources hash (rebuild required)."$'\n'"    recorded $recorded_sources"$'\n'"    actual   $actual_sources")
  fi
elif [[ -f "$BINARY" ]]; then
  stale=()
  while IFS= read -r -d '' src; do
    if [[ "$src" -nt "$BINARY" ]]; then
      stale+=("$(basename "$src")")
    fi
  done < <(find "$NATIVE_DIR" \( -name '*.c' -o -name '*.h' \) -print0)
  if [[ ${#stale[@]} -gt 0 ]]; then
    problems+=("these sources are newer than the committed binary: $(IFS=', '; echo "${stale[*]}")")
  fi
fi

if [[ ${#problems[@]} -gt 0 ]]; then
  echo "input_mirror is OUT OF SYNC with its sources:" >&2
  for p in "${problems[@]}"; do
    echo "  - $p" >&2
  done
  echo "" >&2
  echo "Rebuild and stage the result in the SAME commit as the source change:" >&2
  echo "  ./scripts/build-input-mirror.sh" >&2
  exit 1
fi

echo "input_mirror is in sync with its sources."
