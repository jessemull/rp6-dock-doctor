# Review

> **AI agents — read this file when:** reviewing a PR, reviewing the whole repository, or judging whether a review is complete.

This is the review standard for RP6 Dock Doctor. It defines what a finished review is, how findings are graded, what counts as evidence, and which shortcuts are forbidden. The criteria live in [`criteria/`](criteria/), one file per area. The procedures live in the `pr-review` and `repo-review` skills. The ledger format is [`LEDGER.md`](LEDGER.md) and the report shape is [`REPORT_TEMPLATE.md`](REPORT_TEMPLATE.md).

Review skills and this standard are tracked under `.cursor/skills/` and `.cursor/review/` so a clone can run them. Ledgers under `.review/` stay gitignored and are never committed or run in CI.

A review is not a summary of impressions. It is a record of what was inspected, what was checked against which criterion, what was found, and what could not be checked. A review that hides what it skipped is worse than a short review that says what it skipped.

---

## Kinds of review

| Kind | Scope                                                                                                                                            | Skill         |
| ---- | ------------------------------------------------------------------------------------------------------------------------------------------------ | ------------- |
| PR   | Every file changed between the base (default `origin/main`) and `HEAD`, read in full, plus the callers, tests, docs, and scripts those files touch | `pr-review`   |
| Repo | Every tracked file                                                                                                                               | `repo-review` |

A PR review is not diff-only. The diff says where to start. The review covers whole changed files, deleted code, both sides of renames, and everything that depends on what changed.

---

## Completion criteria

A review is complete only when all of these are true. `node .cursor/review/scripts/check-ledger.js <ledger>` enforces them mechanically; a review whose ledger fails the checker is not finished.

1. Every in-scope file has a ledger row with status `reviewed` or `not-inspected`. `reviewed` rows list the line ranges read, and those ranges cover the whole file (binary and generated files record evidence instead).
2. Every criterion in `.cursor/review/criteria/*.md` that applies to the review kind has a row with status `pass`, `finding`, `not-applicable`, or `not-inspected`.
3. Every `pass` cites evidence: a `path:line`, a command, or a search that was actually run. "Looks fine" is not evidence.
4. Every `not-applicable` and `not-inspected` gives a specific reason.
5. Every required gate (`REQUIRED_GATES` in `scripts/review-lib.js`, listed in `LEDGER.md`) was run and its exit code recorded, or is recorded as `not-run`. The `device` gate alone may be `not-applicable`, and only when no file that ships in the APK is in scope.
6. Every finding was re-checked by a fresh-context verifier (see the skills), has a severity, a confidence, a `path:line`, the criteria it violates, and evidence.
7. The verdict follows the verdict rules below.

---

## Inspection statuses

Files:

| Status          | Meaning                                                                 |
| --------------- | ----------------------------------------------------------------------- |
| `reviewed`      | Read in full; line ranges recorded; evidence describes what was checked |
| `not-inspected` | Not read, with the reason. Forces verdict `incomplete`                  |

Criteria:

| Status           | Meaning                                                                                                                  |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------ |
| `pass`           | Checked; no issue. Evidence required                                                                                     |
| `finding`        | Checked; at least one finding references this criterion                                                                  |
| `not-applicable` | Cannot apply to this scope. Reason must name why (for example "no `.github/` files changed and none reference the change") |
| `not-inspected`  | Applies, but was not checked. Reason required. Forces verdict `incomplete`                                               |

"Reviewed, no issue" and "not inspected" are different results and must never be merged. If a check was not done, say so.

---

## Severity

Severity grades the consequence, not the effort to fix.

### MUST — blocks merge

The change is wrong, unsafe, or can leave a user's handheld worse off. Examples:

- A path that leaves an external controller hidden, grabbed, or dead after a failure, undock, or daemon kill
- Shell or path injection into anything run through PServer as root, or a root operation outside the documented allowlists
- A `/dev/input` node recreated with wider permissions than it had
- A secret or signing material in source, history, logs, or workflow output; a release that can be signed by another key
- A broken contract between the app and the daemon (flags, config JSON, fifo, heartbeat, hidden-state file) or a persisted format change that drops users' data
- Native sources changed without the rebuilt binary and hash, or a release build that R8 breaks
- Network access, a new exported component, or a new root capability added without the owner's decision
- Tests deleted or weakened to pass, or a suppression added to get a gate green

### SHOULD — fix before or right after merge

Real defect or risk with a bounded blast radius. Examples: missing tests for changed behavior, a race with a visible effect, stale or misleading docs and comments, an unbounded retry, an unpinned action, main-thread blocking, a wait the user can see that the code does not need, a privileged command repeated for the same answer, a full MAC address in a log.

### NICE — optional

Clarity, naming, small refactors, documentation polish.

### VERIFY — unproven

A concern that could be serious but was not proven: it needs the handheld, a live AWS or GitHub call, or information outside the repo. VERIFY items are never dropped and never upgraded to MUST without proof. Every finding the verifier could not confirm, and every finding with confidence below 0.7, is VERIFY.

### OUT OF SCOPE

Real issues outside what the review is for (for example product changes). Listed so they are not lost.

### Pre-existing issues

Issues that exist before the change are still reported, with `preExisting: true`. They do not decide a PR's verdict on their own, but they are never omitted.

---

## Confidence

| Value     | Meaning                                                              |
| --------- | -------------------------------------------------------------------- |
| 0.9–1.0   | Proven from code or command output; the failing scenario is concrete |
| 0.7–0.89  | Strong evidence; one assumption is stated                            |
| below 0.7 | Plausible; must be VERIFY                                            |

Confidence never upgrades a severity. Low confidence moves a finding to VERIFY; it does not delete it.

---

## Evidence standard

- Cite `path:line` (or a line range) for every finding and every `pass`.
- When a claim depends on a library or the platform, read the source or docs for the version in `android/gradle/libs.versions.toml` and the RP6's Android 13, not memory.
- When a claim depends on a command, run it and record the command and the result.
- When a claim depends on the handheld (PServer, SELinux, `/dev/input`, Bluetooth, the dock) and was not run on it, say so and use VERIFY.
- Do not trust PR descriptions, commit messages, docs, comments, or another agent's summary. Check them against the code. A doc that disagrees with the code is itself a finding.
- Do not file a finding for a firmware constraint that `docs/TECHNICAL.md` already documents (for example that apps cannot call HID `connect()` on the RP6, which is why the Bluetooth bounce exists), unless the code's handling of it is wrong.

---

## Forbidden shortcuts

Each of these produces a wrong review. None is allowed.

1. Reading only diff hunks instead of whole files.
2. Skipping deleted code, renamed files' old side, tests, scripts, workflows, the C daemon, or docs because they "are not the change".
3. Sampling or spot-checking files in a required area and calling the area passed.
4. Grouping several criteria into one row, or marking a whole area N/A without a row per criterion.
5. Marking a gate "not evaluated" and still approving.
6. Passing a criterion because nothing suspicious appeared in the diff ("no evidence of a problem" is not evidence of no problem).
7. Stopping after the first finding, or after the first few.
8. Dropping a concern because it could not be proven. It becomes VERIFY.
9. Dropping an issue because it is pre-existing.
10. Wrapping up because context is running out. Save the ledger and continue from it.
11. Reporting progress or coverage that no tool result supports.
12. Treating the Kotlin app and the C daemon as one program. They share no types; every contract between them is checked on both sides.
13. Passing slow code because it is correct or off the main thread. Count what it runs (PERF-01).
14. Marking a `device` step passed without the owner's observation or a command result from the handheld.

---

## Verdict rules

| Verdict               | Allowed only when                                                                                     |
| --------------------- | ----------------------------------------------------------------------------------------------------- |
| `incomplete`          | Any `pending` or `not-inspected` row, any gate `not-run`, or the verifier did not run. Always allowed |
| `changes-required`    | A MUST finding introduced by the change, or a failed gate                                             |
| `approve-with-should` | No blocking MUST; at least one SHOULD or VERIFY finding, or a pre-existing MUST                       |
| `approve`             | Only NICE and OUT OF SCOPE findings (or none)                                                         |

For a repo review every finding counts as introduced, so any MUST forces `changes-required`. `approve` means ready, `changes-required` means needs work.

---

## Criteria areas

Each file lists numbered criteria (`AREA-NN`), when the area applies, how to verify each criterion, and automatic-fail signals.

| Prefix | File                                                    | Area                                         |
| ------ | ------------------------------------------------------- | -------------------------------------------- |
| GATE   | [gates.md](criteria/gates.md)                           | Gates and tool evidence                      |
| COR    | [correctness.md](criteria/correctness.md)               | Logic and correctness                        |
| CON    | [contracts.md](criteria/contracts.md)                   | Contracts and integration                    |
| ROOT   | [root.md](criteria/root.md)                             | Root shell, PServer, `/dev/input`            |
| NAT    | [native.md](criteria/native.md)                         | The C daemon                                 |
| AND    | [android.md](criteria/android.md)                       | Android components and platform              |
| BT     | [bluetooth.md](criteria/bluetooth.md)                   | Bluetooth                                    |
| CONC   | [concurrency.md](criteria/concurrency.md)               | Concurrency and timing                       |
| PERF   | [performance.md](criteria/performance.md)               | Performance and responsiveness               |
| ERR    | [errors.md](criteria/errors.md)                         | Errors and failure modes                     |
| SEC    | [security.md](criteria/security.md)                     | Secrets, privacy, and trust boundaries       |
| TEST   | [testing.md](criteria/testing.md)                       | Test quality                                 |
| CI     | [ci-cd.md](criteria/ci-cd.md)                           | Workflows and releases                       |
| INF    | [infrastructure.md](criteria/infrastructure.md)         | AWS infrastructure                           |
| DEP    | [dependencies.md](criteria/dependencies.md)             | Dependencies and supply chain                |
| DOC    | [docs-and-comments.md](criteria/docs-and-comments.md)   | Docs and comments                            |
| ARCH   | [architecture.md](criteria/architecture.md)             | Architecture and maintainability             |
| CONV   | [conventions.md](criteria/conventions.md)               | Conventions tooling does not enforce         |
| PR     | [pr-hygiene.md](criteria/pr-hygiene.md)                 | PR hygiene (PR reviews only)                 |
| DEV    | [device.md](criteria/device.md)                         | On-device checklist on the Retroid Pocket 6  |

---

## Hygiene for authors

- Focused Conventional Commits with no AI attribution; PR body with What / Why / Testing and the device results
- Every gate green locally before asking for review
- No drive-by changes

Related skills: `pr-review`, `repo-review`, `security-review`, `load-context`.
