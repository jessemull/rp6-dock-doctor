# PR hygiene (PR)

**Review kinds:** pr
**Applies when:** every PR review.

## How to review

Read the PR title, body, and commit list (`gh pr view --json title,body,commits` when a PR exists; otherwise the branch log) against the diff.

## Criteria

- **PR-01** (MUST) The PR body says What, Why, and Testing, and matches the diff. Verify: compare the body with the diff.
- **PR-02** (MUST) The PR has one purpose and is small enough to review in one sitting. Verify: group the diff by purpose.
- **PR-03** (MUST) When the device gate is required, the PR body records the `device.md` checklist results. Verify: read the body.
- **PR-04** (SHOULD) The PR links the backlog item or issue it closes. Verify: read the body.
- **PR-05** (SHOULD) The branch is rebased on `main`, with focused commits and no merge commits from `main`. Verify: `git log --oneline --graph <base>..HEAD`.
- **PR-06** (SHOULD) UI changes include a screenshot from the RP6. Verify: read the body.
- **PR-07** (MUST) Breaking changes, persisted-format changes, and new trust boundaries are called out in the body. Verify: compare with CON-09 and SEC-08.

## Automatic-fail signals

- A device-facing PR with no device results.
- A PR body that describes a different change than the diff.
