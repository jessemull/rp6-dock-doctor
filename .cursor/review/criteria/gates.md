# Gates and tool evidence (GATE)

**Review kinds:** pr, repo
**Applies when:** always.
**Policy:** `README.md` (Development), `docs/TECHNICAL.md` (Building from source, Testing), `scripts/hooks/pre-commit`.

## How to review

Run every gate yourself (commands in `.cursor/review/scripts/review-lib.js` `REQUIRED_GATES`, copied into the ledger) and record the command, exit code, and key output. A gate you did not run is `not-run`, which forces `incomplete`. Then look past the exit codes: the tools have blind spots in this repo.

Known blind spots (check by hand):

- Gradle never compiles the C daemon. The committed ELF in `android/app/src/main/assets/input_mirror/` is what ships, so a green `build` says nothing about native changes.
- `./gradlew test` does not run the daemon's host tests; only the `native-test` gate does, and only inside Linux (Docker), because they need `linux/input.h`.
- `daemon-sync` compares the binary with its `.sha256` and, when `input_mirror.sources.sha256` exists, with that sources digest. File mtimes are only the fallback when the sources hash is absent. The gate does not rebuild, so a binary built from other sources with matching hash files passes. Confirm the binary and both hashes changed in the same commit as the sources.
- `build` is a debug build. R8 (`minifyEnabled true`) only runs for release. The only reflection is `PServerExec` calling the platform's `android.os.ServiceManager`, which R8 does not rename, so the app ships no `proguard-rules.pro`. A release build still has to be run on the handheld once before a release.
- Android Lint reads `android/lint.xml` for severity overrides and each module's `lint-baseline.xml` (`app`, `data`, `domain`) for accepted findings. A new entry in either needs a reason in the PR.
- Nothing off the handheld exercises PServer, `/dev/input`, Bluetooth, or the display dock. That is the `device` gate.

## Criteria

- **GATE-01** (MUST) Hooks are installed: `core.hooksPath` is `scripts/hooks` and `scripts/hooks/pre-commit` is executable. Verify: the `hooks` gate.
- **GATE-02** (MUST) Every commit in scope is a Conventional Commit with no AI attribution trailer or line. Verify: the `commits` gate; for a repo review, report upstream commits that fail as pre-existing.
- **GATE-03** (MUST) The debug build succeeds. Verify: the `build` gate.
- **GATE-04** (MUST) JVM unit tests pass in every module. Verify: the `test` gate; record the test counts per module from the Gradle output or `build/test-results`.
- **GATE-05** (MUST) Android Lint exits 0, and warnings in changed files are listed. Verify: the `lint` gate and `android/app/build/reports/lint-results-debug.txt`.
- **GATE-06** (MUST) The daemon host tests pass under ASan and UBSan. Verify: the `native-test` gate; record the `N tests, 0 failed checks` line.
- **GATE-07** (MUST) The committed daemon matches its sources: `daemon-sync` passes, and when any `android/app/src/main/native/*.c|h` changed, the binary and its `.sha256` changed in the same commit. Verify: the gate plus `git log --format=%h --name-only <base>..HEAD -- android/app/src/main/native android/app/src/main/assets/input_mirror`.
- **GATE-08** (MUST) No secret is in the scanned history. Verify: the `secrets` gate reports no leaks.
- **GATE-09** (SHOULD) Open Dependabot alerts are counted and every high or critical one is triaged: fixed, or dismissed on GitHub with a reason. Verify: the `dependencies` gate output, which fails while one is open.
- **GATE-10** (MUST) The `device` gate ran the checklist in `device.md` whenever a file that ships in the APK is in scope; `not-applicable` only when the inventory says it may be, with the reason. Verify: the inventory's "Device gate" line and the gate evidence.
- **GATE-11** (SHOULD) A release build was produced and installed when `proguard-rules.pro`, `minifyEnabled`, reflection in `PServerExec`, or JSON model classes changed. Verify: `cd android && ./gradlew assembleRelease` and DEV-09.
- **GATE-12** (MUST) No suppression was added to get a gate green. Verify: `git diff <base>...HEAD | rg -n "@(file:)?Suppress|@SuppressLint|noinspection|@Ignore|codeql\[|-Wno-|#pragma|continue-on-error|--no-verify|\|\| true|abortOnError|lint-baseline|warningsAsErrors|minBound"` and read each hit, and read any change to `android/detekt.yml`, `android/lint.xml`, a `lint-baseline.xml` or `.clang-tidy`. CodeQL alerts marked `// codeql[...]` are dismissed automatically on `main` (`.github/workflows/codeql.yml`).

## Automatic-fail signals

- A required gate failed, or was not run and the verdict is not `incomplete`.
- Native sources changed without the rebuilt binary and hash in the same commit.
- A suppression or baseline entry that exists only to pass a gate.
