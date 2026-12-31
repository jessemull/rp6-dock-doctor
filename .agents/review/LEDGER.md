# Review ledger

> **AI agents — read this file when:** running `pr-review` or `repo-review`, or fixing a ledger the checker rejected.

The ledger is the record of a review: every in-scope file, every criterion, every gate, and every finding, each with a status and evidence. It lives in `.review/<name>/ledger.json` (gitignored) so it survives context compaction and can be checked by a script. The report in chat is written from the ledger, never the other way around.

---

## Commands

```bash
# Create the ledger skeleton (PR review: changed files vs base)
node .agents/review/scripts/inventory.js --kind pr --base origin/main --init .review/<name>/ledger.json

# Include uncommitted and untracked changes in a PR review
node .agents/review/scripts/inventory.js --kind pr --base origin/main --worktree --init .review/<name>/ledger.json

# Create the ledger skeleton (repo review: every tracked file)
node .agents/review/scripts/inventory.js --kind repo --init .review/<name>/ledger.json

# Print the inventory and chunk plan without writing anything
node .agents/review/scripts/inventory.js --kind pr --base origin/main

# Check the ledger (exit 0 = complete and consistent)
node .agents/review/scripts/check-ledger.js .review/<name>/ledger.json

# Check commit messages (the commits gate)
node .agents/review/scripts/check-commits.js --base origin/main

# Test the review scripts themselves
node --test .agents/review/scripts/*.test.js
```

`inventory.js` fills every row with status `pending`. The checker rejects any `pending` row, so a review cannot be reported as finished until every row has been decided.

---

## Shape

```json
{
  "version": 1,
  "kind": "pr",
  "base": "origin/main",
  "baseSha": "<merge-base sha>",
  "head": "<HEAD sha>",
  "worktree": false,
  "createdAt": "<ISO time>",
  "files": [],
  "criteria": [],
  "gates": [],
  "findings": [],
  "verification": {
    "verifierRan": false,
    "findingsChecked": 0,
    "passesSampled": 0,
    "notes": ""
  },
  "verdict": "pending"
}
```

### `files[]`

| Field                  | Set by    | Meaning                                                                                                                                                                                                                                                                                                                                                                                                               |
| ---------------------- | --------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `path`                 | inventory | Path in the reviewed tree (for deletions, the deleted path)                                                                                                                                                                                                                                                                                                                                                           |
| `change`               | inventory | `A`, `M`, `D`, `R`, `C`, `T`, `U` (PR) or `tracked` (repo)                                                                                                                                                                                                                                                                                                                                                            |
| `oldPath`              | inventory | Old path for renames and copies; read it too                                                                                                                                                                                                                                                                                                                                                                          |
| `category`             | inventory | `source` (`android/*/src/main|debug/`), `native` (`android/app/src/main/native/`), `test` (`android/*/src/test|androidTest|testFixtures/`), `script` (`scripts/`, `*.sh`, `*.ps1`), `workflow` (`.github/`), `infra` (`infra/`), `doc` (`*.md`, `docs/`, `third-party/`, `LICENSE`, `README.txt`), `generated` (Gradle wrapper scripts, `*.sha256`, `gamecontrollerdb.txt`), `binary` (the daemon ELF, images, fonts, the wrapper jar), or `config` |
| `sha256`               | inventory | Content hash; an edit after reading, even with the same line count, fails the check |
| `lineCount`            | inventory | Lines in the version under review (the base version for deletions)                                                                                                                                                                                                                                                                                                                                                    |
| `lineCoverageRequired` | inventory | `false` only for `binary` and `generated`                                                                                                                                                                                                                                                                                                                                                                             |
| `chunks`               | inventory | Suggested `[start, end]` ranges of at most 150 lines                                                                                                                                                                                                                                                                                                                                                                  |
| `status`               | reviewer  | `reviewed` or `not-inspected`                                                                                                                                                                                                                                                                                                                                                                                         |
| `linesRead`            | reviewer  | `[start, end]` ranges actually read; must cover `1..lineCount` when `lineCoverageRequired`                                                                                                                                                                                                                                                                                                                            |
| `evidence`             | reviewer  | What was checked in this file (callers searched, tests read, criteria applied)                                                                                                                                                                                                                                                                                                                                        |
| `reason`               | reviewer  | Required for `not-inspected`                                                                                                                                                                                                                                                                                                                                                                                          |

For a deleted file, read the base version (`git show <baseSha>:<path>`) and record those ranges. For a rename, record the new file's ranges and note in `evidence` that the old side was compared.

### `criteria[]`

| Field                    | Set by    | Meaning                                                                            |
| ------------------------ | --------- | ---------------------------------------------------------------------------------- |
| `id`, `area`, `severity` | inventory | From `.agents/review/criteria/*.md`                                                |
| `status`                 | reviewer  | `pass`, `finding`, `not-applicable`, `not-inspected`                               |
| `evidence`               | reviewer  | Required for `pass` and `finding`. Must cite a `path:line` or a backticked command |
| `reason`                 | reviewer  | Required for `not-applicable` and `not-inspected`                                  |
| `findings`               | reviewer  | Finding IDs; required (non-empty) for `finding`                                    |

### `gates[]`

Required gates, in order: `hooks`, `commits`, `build`, `test`, `lint`, `format`, `static-analysis`, `release-build`, `review-scripts`, `pack-schemas`, `native-test`, `fuzz`, `clang-tidy`, `daemon-sync`, `daemon-rebuild`, `secrets`, `dependencies`, `device`. The commands are in `REQUIRED_GATES` in `scripts/review-lib.js` and are copied into the ledger; replace `<base>` in the `commits` command with the review's base. `native-test`, `fuzz`, `clang-tidy` and `secrets` need Docker (`fuzz` and `clang-tidy` install a package in the image, so they need the network). `pack-schemas` needs Node and the network. `daemon-rebuild` needs the NDK `28.2.13676358`. `dependencies` needs `gh` and Dependabot alerts enabled on the repository.

| Field             | Meaning                                                                                  |
| ----------------- | ---------------------------------------------------------------------------------------- |
| `name`, `command` | Gate and the command to run                                                              |
| `status`          | `passed`, `failed`, `not-run`, or (only `device`) `not-applicable`                       |
| `exitCode`        | Integer exit code; required for `passed` and `failed`                                    |
| `evidence`        | Key output lines; for `not-run` and `not-applicable`, why. At least 5 characters; a `not-applicable` reason needs at least 15      |

`device` may be `not-applicable` only when no in-scope file ships in the APK (any path under `android/` except `src/test`, `src/androidTest`, `src/testFixtures`, `detekt.yml`, `detekt-logic.yml`, `lint.xml` and the lint baselines). The inventory prints which case applies. Whether a gate may be `not-applicable` comes from `REQUIRED_GATES`, not the ledger, so editing the ledger cannot make a gate optional.

### `findings[]`

| Field          | Meaning                                                                          |
| -------------- | -------------------------------------------------------------------------------- |
| `id`           | `F-1`, `F-2`, …                                                                  |
| `severity`     | `MUST`, `SHOULD`, `NICE`, `VERIFY`, `OUT OF SCOPE`                               |
| `confidence`   | 0–1. Below 0.7 requires `VERIFY`                                                 |
| `location`     | `path:line` or `path:start-end`                                                  |
| `criteria`     | Criterion IDs violated; each must list this finding back                         |
| `title`        | Imperative, one line                                                             |
| `detail`       | The failing scenario and why it matters                                          |
| `evidence`     | Lines read, commands run, callers found                                          |
| `verification` | `verified` (fresh-context verifier confirmed) or `unverified` (must be `VERIFY`) |
| `preExisting`  | `true` when the issue exists before the change                                   |

### `verification`

Set `verifierRan: true` only after the fresh-context verifier has re-checked every finding and sampled `pass` rows. Record counts and anything the verifier overturned in `notes`.

### `verdict`

`approve`, `approve-with-should`, `changes-required`, or `incomplete`, following the rules in `.agents/review/REVIEW.md`.

---

## What the checker enforces

- The ledger's `head` matches the current `HEAD`, and its file list matches a fresh inventory (no missing or extra files).
- Every criterion in `.agents/review/criteria/*.md` for this review kind is present exactly once.
- No `pending` rows anywhere; statuses are valid.
- `reviewed` files cover every line when coverage is required.
- `pass` and `finding` rows cite evidence; `not-applicable` and `not-inspected` rows give reasons.
- Findings have valid severity, confidence, location, criteria links in both directions, and evidence; unverified or low-confidence findings are `VERIFY`.
- Required gates are present once each, with exit codes; `not-applicable` only for `device` and only when the scope allows it.
- The verdict is allowed by the rows (for example any `not-inspected` row or `not-run` gate forces `incomplete`).

The checker proves the ledger is complete and consistent. It cannot prove the reviewer read carefully; the fresh-context verifier covers that.
