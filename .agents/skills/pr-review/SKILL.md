---
name: pr-review
description: >-
  Exhaustive PR or branch review for RP6 Dock Doctor: gates, a ledger of every
  file, line, and criterion in .agents/review/criteria/, parallel per-area
  passes, cross-cutting checks, a fresh-context verifier, and a checked report.
  Use when the user asks to review a PR, a branch, or local changes, or to
  re-check the commits that fixed a review's findings.
---

# PR Review

The standard is `.agents/review/REVIEW.md`; the criteria are `.agents/review/criteria/*.md`; the record is the ledger (`.agents/review/LEDGER.md`); the output is `.agents/review/REPORT_TEMPLATE.md`. This skill is the procedure. Follow phases 0 to 10 in order; Phase 11 runs later, and only on request. The review is finished only when `check-ledger` exits 0 and the report is written from the ledger.

Thoroughness beats speed and brevity. A long, complete review is correct; a short one that skipped files or criteria is a failed review. Re-read the **Forbidden shortcuts** in `REVIEW.md` before starting. In particular: read whole files, not hunks; never pass a criterion without evidence; never stop after the first findings; never drop a concern because it is unproven (make it VERIFY) or pre-existing (mark it pre-existing).

Do not edit code, commit, push, or post comments during a review unless the user asks.

---

## Phase 0 — Inputs and context

1. Settle the inputs: the **base** (default `origin/main`; for a stacked PR, its parent branch), whether to include uncommitted work (`--worktree`), and the PR description if there is one (`gh pr view --json title,body,commits` when a PR exists).
2. Load context with the `load-context` skill unless it was done in this session on this branch. At minimum, read `README.md`, `docs/TECHNICAL.md`, `REVIEW.md`, `LEDGER.md`, `REPORT_TEMPLATE.md`, and every criteria file in full.

## Phase 1 — Inventory and ledger

```bash
git fetch origin
node .agents/review/scripts/inventory.js --kind pr --base <base> [--worktree] --init .review/<name>/ledger.json
```

- `<name>` is `pr-<branch>-<short head sha>` (replace `/` with `-`).
- If the ledger already exists, **resume from it**. Do not pass `--force` unless the head changed and you are starting over.
- Read the printed inventory. Note warnings (dirty tree, hooks not installed, Docker missing) and the "Device gate" line; they become gate evidence.
- The ledger is the working memory of the review. Update it on disk after every file and every pass, so the review survives context compaction. If context runs low, keep going from the ledger. Never wrap up early.

## Phase 2 — Gates

Run every gate in the ledger's `gates[]`, in order, from the repository root, and record `status`, `exitCode`, and key output in `evidence`. A failing gate does not stop the review; record it and continue. Run Gradle and Docker outside the sandbox.

| Gate         | What to record                                                                                       |
| ------------ | ---------------------------------------------------------------------------------------------------- |
| hooks        | Exit code; if it fails, the fix is `git config core.hooksPath scripts/hooks`                          |
| commits      | Replace `<base>` with the base; list each failing commit and whether it predates the change          |
| build        | Exit code and any warnings in changed files                                                          |
| test         | Test counts per module from `android/*/build/test-results/`                                          |
| lint         | Exit code and the issues in changed files from `android/app/build/reports/lint-results-debug.txt`    |
| format       | Exit code; the gate checks every file that differs from the root commit                              |
| static-analysis | Detekt issues and the Kover floor result                                                          |
| release-build | Exit code of the R8 build                                                                           |
| review-scripts | Node test counts and the script test output                                                        |
| pack-schemas | Each pack validated                                                                                  |
| fuzz         | Harnesses run and any crash                                                                          |
| clang-tidy   | Exit code and findings                                                                               |
| native-test  | The `N tests, 0 failed checks` line                                                                  |
| daemon-sync  | Exit code and output                                                                                 |
| daemon-rebuild | Whether the rebuilt daemon matches the committed one                                               |
| secrets      | Commits scanned and leaks found                                                                      |
| dependencies | Open alerts per severity; if the API returns 403 or 404, `not-run` because Dependabot alerts are off  |
| device       | The `device.md` checklist results, or `not-applicable` with the inventory's reason                    |

Also run the suppression search from GATE-12, and install the release build when GATE-11 applies.

For the `device` gate: when it is required, connect to the RP6 over wireless debugging and run `device.md`. Ask the owner for the pairing code and port and for every physical step (plugging the display, turning pads on or off), and record only what was observed. If the handheld or the owner is unavailable, record `not-run`; that forces `incomplete`, which is the honest result.

If any gate cannot run, set `not-run` with the reason.

## Phase 3 — Understand the change

1. `git log --oneline <baseSha>..HEAD` and `git diff --stat <baseSha>...HEAD`.
2. State in one paragraph what the change claims to do, and group the files by purpose. This is what COR and PR-01 are checked against.
3. List what the change **should** have touched but did not: tests for changed behavior, docs that name changed things, the other side of an app ↔ daemon contract, the rebuilt daemon binary and hash, the `.ps1` sibling of a `.sh` script. Missing changes are findings.

## Phase 4 — Read every file, line by line

For **each** file in `files[]` (in inventory order; do not skip any category):

1. Read the **whole file** at the reviewed version, chunk by chunk using the ledger's `chunks`. For deletions read `git show <baseSha>:<path>`; for renames also read the old side.
2. Read its diff: `git diff <baseSha>...HEAD -- <path>` (or `git diff <baseSha> -- <path>` with `--worktree`). Read deleted lines as carefully as added ones: removed guards, checks, cleanup, and tests are the most common hidden defects.
3. For every changed symbol, constant, flag, config key, file format, preference key, or path: find every user with `rg -n "<name>"` across `android/`, `scripts/`, `docs/`, and `.github/`, and read those call sites. For C, include the daemon's callers in Kotlin (the command line and files it reads).
4. Read the file's tests and the docs that describe it.
5. Write candidate findings as you go (see Phase 7 for fields). Do not filter yet.
6. Update the ledger row: `status: reviewed`, `linesRead` ranges actually read, and `evidence` naming what was checked. Save.

Binary and generated files still get a row. For the daemon ELF, confirm its `.sha256` and that both changed with the sources (GATE-07).

## Phase 5 — Area passes (parallel subagents)

Every criterion in `criteria[]` gets its own decision. Split the criteria files into groups and run one subagent per group **in parallel**:

1. gates, pr-hygiene, conventions, docs-and-comments, architecture
2. correctness, contracts, errors, concurrency
3. root, native, security
4. android, bluetooth, device
5. ci-cd, infrastructure, dependencies, testing
6. performance

Give each subagent: the repo path, base sha, head sha, the change summary from Phase 3, the file list, the criteria files for its group, and these instructions:

> Read each assigned criteria file in full. For every criterion ID, decide `pass`, `finding`, `not-applicable`, or `not-inspected`. Read the whole files you need; do not rely on diff hunks or on this summary. A `pass` needs evidence citing `path:line` or a backticked command you ran. `not-applicable` needs a specific reason. Report every candidate finding with location, the failing scenario, evidence, a proposed severity, and a confidence. Do not stop after the first findings. Do not edit any file. Return JSON: `{ "criteria": [{ "id", "status", "evidence", "reason", "findings": [<temp ids>] }], "findings": [{ "tempId", "location", "criteria", "severity", "confidence", "title", "detail", "evidence", "preExisting" }] }`.

The device group decides DEV criteria from the `device` gate results; it does not run the handheld itself.

Merge results into the ledger: one row per criterion, findings numbered `F-1`, `F-2`, … with links in both directions. If two subagents report the same issue, merge them into one finding that lists both criteria. Where you disagree with a subagent's pass, re-check it yourself.

If subagents are unavailable, run the same groups sequentially yourself and say so in the report.

## Phase 6 — Cross-cutting passes

Do each of these explicitly and record what you checked in the relevant criterion evidence:

1. **Both sides of the app ↔ daemon contract** (CON-03 to CON-05): command-line flags, config JSON, fifo commands, heartbeat, capture, hidden-state, and pid files, in the Kotlin writer or reader, the C reader or writer, and `docs/PROTOCOL.md`.
2. **Sibling parity** (CON-08): every `.sh`/`.ps1` pair touched, and the hardening flags in both build scripts (NAT).
3. **Root surface** (ROOT): every string that reaches PServer or `PrivilegedHookShell`, traced to its inputs; every chmod, mknod, chown, and setxattr.
4. **Removed code**: list every deleted line that was a guard, check, cleanup, error path, assertion, or doc statement, and confirm each removal is intended and safe.
5. **Weakened tests** (TEST-02, TEST-03): compare changed tests old against new. Any loosened assertion, removed case, lowered check count, or broadened fake is a finding unless justified.
6. **Comments and docs** (DOC-01, DOC-02, DOC-04): for every changed function, re-read nearby comments and confirm they are still true and state constraints, not narration. Search the docs for changed names.
7. **Pre-existing issues**: issues found in the files you read are reported with `preExisting: true`. Do not omit them.
8. **Cost of each action** (PERF-01, PERF-02): for every user action or tick that reaches a changed function, the list of privileged commands and slow reads it runs and how many times, before and after the change. Include actions whose slow code is in files the change does not touch.
9. **What is missing**: tests, docs, device results, and trust-boundary call-outs (PR-03, PR-07, SEC-08) the change needed but does not have.

## Phase 7 — Findings

Each finding in the ledger has: `id`, `severity`, `confidence`, `location`, `criteria`, `title` (imperative), `detail` (the concrete failing scenario and why it matters), `evidence`, `verification`, `preExisting`. Rules from `REVIEW.md`:

- Confidence below 0.7, or not confirmed by the verifier, means severity `VERIFY`. Unproven is never dropped.
- Severity follows the definitions and examples in `REVIEW.md`, not how much work the fix is.
- One finding per root cause; list every location in `detail` when the same defect appears in several places.
- Do not file a finding for a firmware constraint `docs/TECHNICAL.md` already documents, unless the handling of it is wrong.

## Phase 8 — Fresh-context verifier

Launch **one new subagent** that has not seen your reasoning. Give it only: the repo path, base and head shas, the ledger path, and these instructions:

> You are verifying a code review. For every finding in the ledger, re-derive it from the code and commands yourself: confirm it, overturn it (say why, with evidence), or mark it unproven. Then sample at least 10 `pass` criterion rows, or 20% if there are more than 50, choosing MUST criteria first, and check each pass against the code. Finally list anything in the diff that no finding and no criterion evidence covers. Do not trust the ledger's evidence; check it. Do not edit any file. Return JSON: `{ "findings": [{ "id", "result", "evidence" }], "passes": [{ "id", "result", "evidence" }], "uncovered": [...] }`.

Apply the results:

- Confirmed: `verification: verified`.
- Unproven: `verification: unverified`, severity `VERIFY`.
- Overturned: remove the finding only when the verifier's evidence is convincing; record it in `verification.notes`.
- A pass row the verifier rejects: re-check it and change it to `finding` when the verifier is right.
- Uncovered items: review them and add rows or findings.

Set `verification.verifierRan: true`, `findingsChecked`, `passesSampled`, and `notes`.

## Phase 9 — Self-audit and check

Before the verdict, answer these in `verification.notes` and fix any "no":

- Did I read every line of every file whose coverage is required, including tests, scripts, workflows, C sources, and deleted files?
- Does every criterion row have its own evidence or reason?
- Did I search callers for every changed symbol, in Kotlin, C, scripts, and docs?
- Did I compare both sides of every app ↔ daemon contract the change touches?
- Did the device gate run, or is it honestly `not-run` or `not-applicable`?
- Did I report pre-existing issues in the files I read?
- Is anything I noticed missing from the findings?

Set the verdict using the rules in `REVIEW.md`, then run:

```bash
node .agents/review/scripts/check-ledger.js .review/<name>/ledger.json
```

Fix every problem it reports and run it again until it exits 0. Never edit the ledger just to satisfy the checker (for example by inventing evidence or marking unread lines as read); if the work was not done, do the work or mark the row `not-inspected` with the reason.

## Phase 10 — Report

Write the report in chat following `REPORT_TEMPLATE.md`, from the ledger. Its rules apply in full: list every finding at every severity, put each product choice to the owner instead of deciding it, keep the fix list to what you can change, and list every visible change the fixes would make (not those already in the change under review). Do not soften MUST or SHOULD items, and do not add findings that are not in the ledger. Gates, coverage, and evidence stay in the ledger.

Then wait. Change nothing until the owner says to, and follow "After go" in the template when they do.

Post to GitHub only when the user asks.

## Phase 11 — Follow-up review of the fixes

The fix commits have not been reviewed by anyone. This is one short pass over them, looking for regressions that fixing introduced.

**Only when the developer asks.** Do not start it yourself. After the fixes are committed, say in one line that the new commits are unreviewed and can be checked, then stop.

**Only once.** Fixes made from this pass are not reviewed again. Say so when you report it.

1. Scope: the commits after the head sha recorded in the ledger. List them. Leave out commits that only merge the base branch, but say so if a merge needed conflicts resolved, and include those files.
2. Run the gates that cover the files those commits touch.
3. Read every changed line with its surrounding function. For each fix, check that it does what its item said, that callers and the other side of any contract still hold, that it adds no repeated read or wait (PERF-09), and that its test would fail without it.
4. Launch **one new subagent** with only the repo path and the commit range. Ask it for regressions and for changes that no report item asked for, and to edit nothing. Confirm each thing it finds before listing it.
5. Write `.review/<name>/follow-up.md` with the range, the gate results, and the findings. No criteria ledger, and the original ledger is not edited.
6. Report with the headings in `REPORT_TEMPLATE.md`, leaving out the file counts. A clean pass is a few lines: the range, what ran, and "No regressions found." Then wait, as in Phase 10.

## Companion skills

`security-review` for a deeper pass on root, secrets, and release signing. It maps to the criteria files; it does not replace the ledger.
