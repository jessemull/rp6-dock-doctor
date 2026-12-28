#!/bin/sh
# Refresh the bundled SDL_GameControllerDB, keeping only platform:Linux entries.
# The daemon reads the pad's Linux event stream, and the app resolves database indices with SDL's
# Linux walk; entries for other platforms number their controls differently and must not ship.
#
# Pin the upstream commit below and update third-party/gamecontrollerdb/NOTICE.md in the same change.
set -eu
UpstreamCommit='92580540a27913da37a34cfcc006f973d471c081'
source="https://raw.githubusercontent.com/mdqinc/SDL_GameControllerDB/$UpstreamCommit/gamecontrollerdb.txt"
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
target="$root/android/data/src/main/assets/gamecontrollerdb.txt"
tmp=$(mktemp)
kept=$(mktemp)
trap 'rm -f "$tmp" "$kept"' EXIT
curl -fsSL "$source" -o "$tmp"
# Filtered aside first, so a download with nothing to keep leaves the bundled database alone.
if ! grep 'platform:Linux' "$tmp" > "$kept"; then
  echo "No platform:Linux entries in $source; $target is unchanged." >&2
  exit 1
fi
tr -d '\r' < "$kept" > "$target"
echo "Pinned upstream $UpstreamCommit"
echo "Kept $(grep -c 'platform:Linux' "$target" || true) Linux entries"
