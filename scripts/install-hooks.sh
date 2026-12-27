#!/bin/sh
# Point this clone's git hooks at the ones tracked in the repo (POSIX counterpart of install-hooks.ps1).
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
git config core.hooksPath scripts/hooks
printf '%s\n' "core.hooksPath -> scripts/hooks" \
    "Hooks: pre-commit (spotlessCheck + daemon binary / FORCE_DOCK guards), commit-msg"