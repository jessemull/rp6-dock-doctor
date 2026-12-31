---
name: repo-review
description: >-
  Exhaustive whole-repository audit for RP6 Dock Doctor: every tracked file read
  line by line, every criterion in .agents/review/criteria/ decided with
  evidence, gates, a doc-drift pass, a fresh-context verifier, a checked
  ledger, and a remediation backlog. Use for release readiness or "review the
  repo".
---

# Repository Review

Same standard, ledger, and report as `pr-review` (`.agents/review/REVIEW.md`, `.agents/review/`), applied to **every tracked file** instead of a diff. Read the `pr-review` skill first; this skill lists only what differs. Every rule there applies: whole files, one row per criterion, evidence for every pass, VERIFY for anything unproven, the fresh-context verifier, and `check-ledger` exiting 0 before the report.

The repository is a few hundred tracked files: Kotlin in four Gradle modules, the C daemon and its host tests, scripts, docs, pack JSON, and binary assets (the daemon ELF, fonts, images) that need a row but not line coverage. That is too much for one context window, so the work is partitioned and the ledger carries state. Do not shrink the scope to fit; add partitions.

Do not fix anything during the review. Fixes come afterwards, as separate PRs from the backlog.

---

## Phase 0 — Context

Run the `load-context` skill, then read every file in `docs/` and `.agents/review/`. A repo review that has not read every doc cannot judge drift.

## Phase 1 — Inventory and ledger

```bash
git fetch origin
git status --short   # a repo review reads files as they are on disk; commit or stash first
node .agents/review/scripts/inventory.js --kind repo --init .review/repo-<short head sha>/ledger.json
```

Resume an existing ledger instead of starting over.

## Phase 2 — Gates

All gates from `pr-review` Phase 2. A repo review always has files that ship in the APK in scope, so the `device` gate is required: run the full `device.md` checklist with the owner, or record `not-run`. For `commits`, check the branch against `origin/main`; for a repo review, also run `node .agents/review/scripts/check-commits.js --base $(git rev-list --max-parents=0 HEAD | tail -1)` and report older failures as pre-existing. Run the GATE-11 release build.

## Phase 3 — Partitioned line-by-line reading

Split `files[]` into partitions of roughly 1,500–2,500 lines of required coverage, keeping related files together. Start from these and split any that are too large:

1. `android/app/src/main/native/`, `android/app/src/test/native/`, `scripts/build-input-mirror.*`, `scripts/check-input-mirror-sync.*`
2. `android/data/src/main/` shell, PServer, process, and files code (`PServer*`, `pack/PrivilegedHookShell`, `ShellQuote`, `RootMirrorProcessRepository`, `InputMirrorFiles`, `MirrorShell`), with their tests
3. The rest of `android/data/src/main/` (Bluetooth, devices, packs, diagnostics, preferences, `InputMirrorGraph`), with their tests
4. `android/domain/` and `android/protocol/` (main, test and the golden files)
5. `android/app/src/main/` Kotlin outside `ui/`, the manifest, resources, `proguard-rules.pro` when present, and `android/app/src/test/` Kotlin
6. `android/app/src/main/java/**/ui/`
7. `android/app/src/main/assets/` (pack JSON, `input_mirror/README.txt`), Gradle files, `android/build-logic/`, `detekt.yml`, `detekt-logic.yml`, `lint.xml`, `libs.versions.toml`, the wrapper
8. `scripts/` (the rest), `scripts/hooks/`, `.github/`, `infra/` when present
9. `README.md`, `docs/`, `third-party/`, `LICENSE`, `.gitignore`, other root files
10. `.agents/`, `.claude/`, `AGENTS.md`

Run one subagent per partition in parallel. Each reads every line of its files, applies **every** criteria file, and returns per-file `linesRead` and evidence, per-criterion observations, and candidate findings in the JSON shape from `pr-review` Phase 5. A criterion is decided for the whole repo: a `pass` cites evidence from every partition where it applies, and any partition's finding makes the row a `finding`.

Record each file as its partition finishes. Binary and generated files still get a row.

## Phase 4 — Area passes across the whole repo

Run the area groups from `pr-review` Phase 5 again, this time across the whole repository, so cross-file problems surface: a flag the app passes that the daemon does not parse, a config key read with a different default on each side, a node mode the docs describe differently from `hide_nodes.c`, a pack field the loader ignores, a keep rule for a class that no longer exists.

## Phase 5 — Cross-cutting passes

Everything in `pr-review` Phase 6, applied repo-wide, plus:

1. **Doc drift.** Check every factual claim in `README.md`, `docs/*.md`, `android/app/src/main/assets/input_mirror/README.txt`, and the third-party notices against the code: commands, paths, flags, formats, permissions, modes, and behavior. Each false claim is a DOC-02 or DOC-03 finding with `path:line` on both sides.
2. **Template versus live.** AWS and GitHub settings that cannot be confirmed from the repo (the IAM role, the secret's policy, branch rulesets, the `release` environment, Dependabot settings) are VERIFY with the exact `aws` or `gh` command that would prove it.
3. **Dead code.** Unused classes, functions, resources, keep rules, scripts, and dependencies (ARCH-06, DEP-08).
4. **Action cost inventory.** For every action listed in `criteria/performance.md`, the privileged commands and slow reads it runs and how many times, traced across modules (PERF-01 to PERF-04). Put the table in the ledger as evidence, slowest first.
5. **Root surface inventory.** List every command the app can run as root and every file or node it changes, and compare with the README's account of what runs as root (ROOT, DOC-03).

## Phase 6 — Findings, verifier, check

Phases 7–9 of `pr-review`, unchanged. Every finding in a repo review is effectively pre-existing; set `preExisting: true`, and remember that any MUST forces `changes-required`.

Sample at least 20% of `pass` rows for the verifier, MUST criteria first.

## Phase 7 — Report and backlog

Write the report with `.agents/review/REPORT_TEMPLATE.md`, and save the same text to `.review/repo-<short head sha>/REPORT.md` beside the ledger; `product-audit` reads it from there. `approve` means ready; `changes-required` means needs work.

Then add a **Remediation backlog**: group findings into proposed fix PRs, each with a Conventional branch name, the finding IDs it closes, the files it touches, the tests it needs, whether the device gate applies, and its risk. Order MUST groups first, then by blast radius: root and `/dev/input` safety, then secrets and release signing, then the app ↔ daemon contract and correctness, then CI and dependencies, then the rest. Keep each PR small enough to review in one sitting.
