#!/bin/sh
# Refresh the bundled SDL_GameControllerDB, keeping only platform:Linux entries.
# The daemon reads the pad's Linux event stream, and the app resolves database indices with SDL's
# Linux walk; entries for other platforms number their controls differently and must not ship.
#
# Pin the upstream commit below and update third-party/gamecontrollerdb/NOTICE.md in the same change.
set -eu
UpstreamCommit='7593c5fe37f730b9a0dba7f60e1cb2d22ee6e4de'
source="https://raw.githubusercontent.com/mdqinc/SDL_GameControllerDB/$UpstreamCommit/gamecontrollerdb.txt"
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
target="$root/android/data/src/main/assets/gamecontrollerdb.txt"
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
curl -fsSL "$source" -o "$tmp"
awk '/^#/ || /platform:Linux/' "$tmp" > "$target"
echo "Pinned upstream $UpstreamCommit"
echo "Kept $(grep -c 'platform:Linux' "$target" || true) Linux entries"
