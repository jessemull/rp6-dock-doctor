# Review report template

> **AI agents — read this file when:** writing the final report for `pr-review` or `repo-review`.

Write the report from the ledger after `node .cursor/review/scripts/check-ledger.js` passes, or after it fails only because the review is honestly `incomplete`. Use every section, in this order. Write `(no items)` for an empty section. One bullet is one task.

Finding bullet format:

```
- `path:line` — Imperative task. Why it matters (one sentence). [F-n · CRITERION-ID · confidence 0.9 · verified]
```

Mark pre-existing findings with `· pre-existing`.

---

## 1. Verdict

One line: `approve`, `approve-with-should`, `changes-required`, or `incomplete`, and the single most important reason.

## 2. Scope

- Kind (PR or repo), base and head SHAs, worktree changes included or not
- Files in scope by category, total lines, chunks read
- Ledger path and the checker result (exit code and remaining errors, if any)

## 3. Gates

| Gate | Command | Result | Evidence |
| ---- | ------- | ------ | -------- |

Every required gate appears. `not-run` and `not-applicable` state why.

## 4. Findings

### [MUST]

### [SHOULD]

### [NICE TO HAVE]

### [VERIFY]

### [OUT OF SCOPE]

## 5. Not inspected

Every `not-inspected` file and criterion, with the reason and what it would take to inspect it. If this section has items, the verdict is `incomplete`.

## 6. Coverage summary

- Files: reviewed / in scope
- Criteria: pass / finding / not-applicable / not-inspected, per area
- Verifier: findings checked, findings overturned, passes sampled

## 7. Cross-cutting checks

One line each, with evidence: callers of changed symbols, app ↔ daemon contract on both sides, `.sh`/`.ps1` parity, removed guards, weakened or deleted tests, comment and doc consistency, pre-existing issues in touched files.

## 8. Strengths

Concrete things done well, with `path:line`.

## 9. Test plan

Commands and on-device checks the author should run, including anything only the handheld can prove.

## 10. Residual risk

What could still be wrong after this review, and why (for example "PServer behavior under a different firmware build was not exercised").
