---
name: load-context
description: >-
  Get oriented in RP6 Dock Doctor before work: read the core docs, map the code
  without reading it all, and report the repository state. Use at the start of a
  session, before a review, or when the user says load context or get up to
  speed.
---

# Load Context

Learn enough to know where to look, then read code when a task needs it. This skill is read-only. It changes no files and runs no gates.

## Read

1. `README.md`
2. `docs/TECHNICAL.md`
3. `docs/PROTOCOL.md`

Read nothing else in full. In particular, do not read through the source or the tests.

## Map

```bash
ls docs .cursor/skills .cursor/review/criteria scripts
git ls-files 'android/*.kt' 'android/*.c' 'android/*.h' | grep -v '/src/test' | xargs wc -l
git status --short --branch
git log --oneline -10
git config core.hooksPath
command -v docker gh adb
```

## Read later, when the task touches it

Before you change or judge a file, read it, its tests, and its callers. Also read:

| Task touches | Read |
| --- | --- |
| Device packs or system extras | `docs/PACKS.md`, `docs/schemas/` |
| The daemon or the app-daemon contract | `android/app/src/main/assets/input_mirror/README.txt`, the protocol golden files |
| Device checks or recovery | `docs/DEVICE_TESTING.md`, `docs/RECOVERY.md` |
| Releases or CI | `docs/RELEASING.md`, `.github/` |
| A review | `.cursor/review/REVIEW.md`, `LEDGER.md`, `REPORT_TEMPLATE.md`, and the criteria for the area |

## Watch for

- A daemon flag, command, or config key changed on one side only.
- Native sources committed without the rebuilt binary and hashes.
- Wider permissions on a `/dev/input` node.
- A root command built from unquoted input.

## Report

Reply in a few short lines, then wait:

- Branch, uncommitted changes, whether hooks are installed, and which of Docker, `gh`, and `adb` are available.
- Any contradiction you noticed, with `path:line`, or nothing.
- "Context loaded. Code is read as tasks need it."

Do not claim to have read files you only listed.
