#!/usr/bin/env bash
# Host tests for scripts/hooks/pre-commit, run in throwaway repositories.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILED=0
NATIVE=android/app/src/main/native
ASSET=android/app/src/main/assets/input_mirror/input_mirror

# gradlew stands in for Spotless, which is not under test.
new_repo() {
  REPO="$(mktemp -d "$WORK/repo.XXXXXX")"
  git -C "$REPO" init -q
  git -C "$REPO" config user.email test@example.com
  git -C "$REPO" config user.name Test
  mkdir -p "$REPO/android" "$REPO/$NATIVE" "$REPO/$(dirname "$ASSET")"
  printf '#!/bin/sh\nexit 0\n' > "$REPO/android/gradlew"
  chmod +x "$REPO/android/gradlew"
  printf 'int main(void) { return 0; }\n' > "$REPO/$NATIVE/x.c"
  git -C "$REPO" add -A
  git -C "$REPO" commit -qm base
}

# expect <name> <pass|refuse>: runs the hook on what is staged.
expect() {
  local status=0 out
  out=$(cd "$REPO" && sh "$ROOT/scripts/hooks/pre-commit" 2>&1) || status=$?
  if { [ "$2" = pass ] && [ "$status" -eq 0 ]; } || { [ "$2" = refuse ] && [ "$status" -ne 0 ]; }; then
    echo "ok   $1"
  else
    echo "FAIL $1 (exit $status)"
    printf '%s\n' "$out" | sed 's/^/     /'
    FAILED=1
  fi
}

new_repo
echo 'int y;' >> "$REPO/$NATIVE/x.c"
git -C "$REPO" add -A
expect "a source change without the binary is refused" refuse

new_repo
git -C "$REPO" mv "$NATIVE/x.c" x.txt
expect "a source renamed out of the directory is refused" refuse

new_repo
echo 'int y;' >> "$REPO/$NATIVE/x.c"
printf 'binary' > "$REPO/$ASSET"
shasum -a 256 "$REPO/$ASSET" | cut -d' ' -f1 > "$REPO/$ASSET.sha256"
shasum -a 256 "$REPO/$NATIVE/x.c" | cut -d' ' -f1 | shasum -a 256 | cut -d' ' -f1 > "$REPO/$ASSET.sources.sha256"
git -C "$REPO" add -A
expect "a source change with its rebuilt binary passes" pass

# commit_build commits the base binary with hashes that match it and the base source.
record_sources() {
  shasum -a 256 "$REPO/$NATIVE/x.c" | cut -d' ' -f1 | shasum -a 256 | cut -d' ' -f1 > "$REPO/$ASSET.sources.sha256"
}
commit_build() {
  printf 'binary' > "$REPO/$ASSET"
  shasum -a 256 "$REPO/$ASSET" | cut -d' ' -f1 > "$REPO/$ASSET.sha256"
  record_sources
  git -C "$REPO" add -A
  git -C "$REPO" commit -qm build
}

new_repo
commit_build
echo '// note' >> "$REPO/$NATIVE/x.c"
record_sources
git -C "$REPO" add -A
expect "a source change that rebuilds to the same binary passes" pass

new_repo
commit_build
echo 'int y;' >> "$REPO/$NATIVE/x.c"
record_sources
printf 'rebuilt' > "$REPO/$ASSET"
shasum -a 256 "$REPO/$ASSET" | cut -d' ' -f1 > "$REPO/$ASSET.sha256"
git -C "$REPO" add "$NATIVE/x.c" "$ASSET.sources.sha256"
expect "a rebuilt binary left unstaged is refused" refuse

new_repo
commit_build
echo 'int y;' >> "$REPO/$NATIVE/x.c"
git -C "$REPO" add -A
expect "a source change without a new sources hash is refused" refuse

exit $FAILED
