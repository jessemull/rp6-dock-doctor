#!/usr/bin/env bash
# The database refresh must not replace the bundled file when the download has nothing to keep.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

assets="$work/android/data/src/main/assets"
mkdir -p "$work/scripts" "$work/bin" "$assets"
cp "$root/scripts/refresh-gamecontrollerdb.sh" "$work/scripts/"

# Stands in for the download: writes $DOWNLOAD to the -o path.
cat > "$work/bin/curl" <<'STUB'
#!/bin/sh
while [ "$1" != "-o" ]; do shift; done
printf '%b' "$DOWNLOAD" > "$2"
STUB
chmod +x "$work/bin/curl"

refresh() {
  DOWNLOAD="$1" PATH="$work/bin:$PATH" sh "$work/scripts/refresh-gamecontrollerdb.sh" >/dev/null 2>&1
}

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

echo "bundled" > "$assets/gamecontrollerdb.txt"
if refresh 'aa,Pad,platform:Windows,\n'; then
  fail "a download with no Linux entries succeeded"
fi
[[ "$(cat "$assets/gamecontrollerdb.txt")" == "bundled" ]] || fail "the bundled database was replaced"

refresh 'aa,Pad,platform:Windows,\nbb,Pad,platform:Linux,\r\n' || fail "a good download failed"
[[ "$(cat "$assets/gamecontrollerdb.txt")" == "bb,Pad,platform:Linux," ]] || fail "wrong entries kept"

echo "refresh-gamecontrollerdb: ok"
