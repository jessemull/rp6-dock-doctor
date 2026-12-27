# Test quality (TEST)

**Review kinds:** pr, repo
**Applies when:** always. A change with no test diff still needs this area: would the existing tests fail if the new behavior broke?
**Policy:** `docs/TECHNICAL.md` (Testing).

## How to review

There are JVM unit tests in each module's `src/test` (`:app` uses Robolectric and Roborazzi screenshots), the daemon's host tests in `android/app/src/test/native/daemon_test.c` and fuzz harnesses in `test/native/fuzz/`, node tests for the review scripts, shell tests in `scripts/tests/`, and no instrumentation tests. Kover measures JVM line coverage, and `koverVerify` fails below each module's floor (the `kover` block in its `build.gradle`); a lowered floor is a weakened test. Screenshot verification is non-blocking in CI. For each changed branch, name the test that fails if the branch is flipped; if only the handheld can prove it, name the device check instead.

## Criteria

- **TEST-01** (MUST) Every changed behavior has a JVM or host test that fails if it breaks, or, when only the handheld can show it, a recorded device check in the PR. Verify: name the mutation and the test, or the device check.
- **TEST-02** (MUST) No test is deleted, `@Ignore`d, or weakened (assertion removed, matcher broadened, check count lowered) without a stated reason. Verify: read every removed test line.
- **TEST-03** (MUST) Assertions check the outcome the test name claims: the slot assigned, the command string built, the node restored, the config parsed. Verify: read each new assertion.
- **TEST-04** (SHOULD) Fakes behave like the real thing: a `MirrorShell` fake does not return multi-line output or exit codes PServer never gives, and fake devices carry realistic ids. Verify: compare each fake with the real implementation.
- **TEST-05** (SHOULD) Time is controlled: coroutine tests use a test dispatcher and virtual time, and no test sleeps. Verify: search `Thread.sleep` and `delay(` in changed tests.
- **TEST-06** (SHOULD) Error paths are tested: PServer unavailable, malformed pack or config JSON, missing files, permission denied, device gone. Verify: compare test cases with the branches.
- **TEST-07** (SHOULD) Framework code that unit tests cannot reach (services, receivers, the tile, Compose screens) has a device check recorded. Verify: list those files and the checks.
- **TEST-08** (SHOULD) Pure logic lives in `:domain` or pure functions in `:data`, where it is testable on the JVM. Verify: new logic's location.
- **TEST-09** (MUST) New tests are picked up: Kotlin tests sit under `src/test`, and new host tests are registered in `daemon_test.c`'s runner. Verify: the gate output lists them.

## Automatic-fail signals

- A behavior change with neither a failing test nor a device check.
- A test weakened or skipped to get green.
