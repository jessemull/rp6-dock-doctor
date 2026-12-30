#!/usr/bin/env bash
# Host tests for scripts/changelog-section.sh against temporary changelogs.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILED=0

# The script reads the CHANGELOG.md next to its own directory, so it runs from a copy.
mkdir -p "$WORK/scripts"
cp "$ROOT/scripts/changelog-section.sh" "$WORK/scripts/"

# run <args>: sets OUT (stdout), ERR and STATUS.
run() {
  STATUS=0
  OUT=$("$WORK/scripts/changelog-section.sh" "$@" 2>"$WORK/err") || STATUS=$?
  ERR=$(cat "$WORK/err")
}

# expect <name> <status> <exact stdout> [stderr substring]
expect() {
  if [[ $STATUS -eq $2 && "$OUT" == "$3" && "$ERR" == *"${4:-}"* ]]; then
    echo "ok   $1"
  else
    echo "FAIL $1 (status $STATUS)"
    printf '%s\n' "$OUT" "$ERR" | sed 's/^/     /'
    FAILED=1
  fi
}

cat > "$WORK/CHANGELOG.md" <<'MD'
# Changelog

## [Unreleased]

## [0.4.0] - Unreleased

- Candidate note.

## [0.3.0]

- Heading without a date.

## [0.2.0] - 2026-12-18

### Added

- Second release.

## [0.1.5] - 2026-11-30


## [0.1.4] - 2026-11-20
## [0.1.3] - 2026-11-10

[0.2.0]: https://example.invalid/0.2.0
MD

run 0.2.0
expect "prints a dated section without its heading" 0 $'### Added\n\n- Second release.'
run 0.2.0-rc1
expect "an rc reads the section of its release" 0 $'### Added\n\n- Second release.'
run 0.4.0-rc2
expect "an rc accepts an Unreleased section" 0 "- Candidate note."
run 0.4.0
expect "a release rejects an Unreleased section" 1 "" "needs a release date"
run 0.3.0
expect "a release rejects a heading without a date" 1 "" "needs a release date"
run 0.3.0-rc1
expect "an rc accepts a heading without a date" 0 "- Heading without a date."
run 9.9.9
expect "a missing section fails" 1 "" "has no '## [9.9.9]' section"
run 9.9.9-rc1
expect "a missing rc section names the release" 1 "" "has no '## [9.9.9]' section"
run 0.1.5
expect "a section of blank lines is empty" 1 "" "section for 0.1.5 is empty"
run 0.1.4
expect "a heading followed by a heading is empty" 1 "" "section for 0.1.4 is empty"
run 0.1.3
expect "link references are not notes" 1 "" "section for 0.1.3 is empty"
run 0.1.3-rc1
expect "an rc rejects an empty section" 1 "" "section for 0.1.3 is empty"
run
expect "no argument is bad usage" 2 "" "usage:"
run 0.2.0 extra
expect "two arguments are bad usage" 2 "" "usage:"

printf '## [1.0.0] - 2026-12-01\n\n- Last section.\n' > "$WORK/CHANGELOG.md"
run 1.0.0
expect "the last section runs to the end of the file" 0 "- Last section."

# Unescaped, the dots of 0.2.0 would match the x's of this heading.
printf '## [0x2x0] - 2026-12-01\n\n- Not this one.\n' > "$WORK/CHANGELOG.md"
run 0.2.0
expect "dots in the version are literal" 1 "" "has no '## [0.2.0]' section"

rm "$WORK/CHANGELOG.md"
run 1.0.0
expect "a missing changelog fails" 1 "" "has no '## [1.0.0]' section"

exit $FAILED
