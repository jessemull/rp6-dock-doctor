#!/usr/bin/env bash
# Print the CHANGELOG.md section for a version, without its heading, for the release notes.
# Usage: scripts/changelog-section.sh 0.2.0 | 0.2.0-rc1
# An rc reads the section of the version it is a candidate for. A final release needs a dated
# heading ("## [0.2.0] - 2026-12-18"); an rc may still be "Unreleased". Fails when the section is
# missing or empty, so a tag cannot ship without notes.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CHANGELOG="$ROOT/CHANGELOG.md"

if [[ $# -ne 1 ]]; then
  echo "usage: $0 <version>" >&2
  exit 2
fi
version="$1"
base="${version%%-rc*}"

heading="$(grep -E "^## \[${base//./\\.}\]" "$CHANGELOG" || true)"
if [[ -z "$heading" ]]; then
  echo "CHANGELOG.md has no '## [$base]' section." >&2
  exit 1
fi
if [[ "$version" == "$base" ]] && ! [[ "$heading" =~ \ -\ [0-9]{4}-[0-9]{2}-[0-9]{2}$ ]]; then
  echo "CHANGELOG.md section for $base needs a release date: '## [$base] - YYYY-MM-DD'." >&2
  exit 1
fi

body="$(awk -v h="$heading" '
  $0 == h { on = 1; next }
  on && /^## \[/ { exit }
  on && /^\[[^]]+\]: / { exit }
  on { print }
' "$CHANGELOG" | sed -e '/./,$!d')"
if ! printf '%s' "$body" | grep -q '[^[:space:]]'; then
  echo "CHANGELOG.md section for $base is empty." >&2
  exit 1
fi
printf '%s\n' "$body"
