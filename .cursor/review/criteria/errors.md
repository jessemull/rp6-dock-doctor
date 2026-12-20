# Errors and failure modes (ERR)

**Review kinds:** pr, repo
**Applies when:** any code that can fail is in scope: root calls, file and process operations, parsing, Bluetooth, pack hooks, scripts, workflows.
**Policy:** `docs/TECHNICAL.md`. **References:** OWASP Top 10:2025 A10 Mishandling of Exceptional Conditions.

## How to review

List every operation in scope that can fail. For each, answer: what fails, who notices, what the user sees, what is logged, and what state is left. The failure to look for first is one that leaves the user's controller hidden, grabbed, or dead.

## Criteria

- **ERR-01** (MUST) Every failure leaves the user with working controls: the external pad visible again (restored or healed), the built-in pad working, nothing grabbed. Verify: walk each failure in the start, run, and stop paths.
- **ERR-02** (MUST) No swallowed errors: every `catch` and `runCatching` logs through `AppLog`, surfaces to the user, or rethrows, and an intentional swallow has a comment saying why. Verify: search `catch` and `runCatching` in scope.
- **ERR-03** (MUST) When PServer is unavailable, or answers but cannot run commands, the user is told; the app does not install fine and silently do nothing. Verify: the availability check and where its result is shown.
- **ERR-04** (SHOULD) User-visible errors say what to do next (connect a display, grant a permission, restart). Verify: read new messages and notification text.
- **ERR-05** (MUST) A partial start rolls back: if hiding, grabbing, or writing the pid file fails part-way, nothing is left half-done. Verify: walk each start step failing in turn.
- **ERR-06** (SHOULD) Retries are bounded and cannot loop on a permanent error. Verify: each retry's exit condition.
- **ERR-07** (SHOULD) Scripts fail loudly: bash uses `set -euo pipefail`, PowerShell uses `$ErrorActionPreference = 'Stop'`, and nothing masks an exit code. Verify: read changed scripts.
- **ERR-08** (SHOULD) Logs name the failing component (PServer, daemon, Bluetooth, pack hook) with enough context to diagnose from a diagnostics report, and nothing logs on every tick. Verify: read new log lines.

## Automatic-fail signals

- A failure path that strands a hidden or grabbed controller.
- A `catch` that discards the error with no comment, log, or state change.
