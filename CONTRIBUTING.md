# Contributing

Thanks for helping improve RP6 Dock Doctor. This project targets the Retroid Pocket 6 and privileged firmware services; changes that affect root commands, `/dev/input`, or the native daemon need extra care.

## Before you open a pull request

- One logical change per pull request.
- Use [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:`, `chore:`, and so on). Pull request titles should follow the same style.
- Do not commit secrets, keystores, or `local.properties`.

## Development setup

You need **JDK 17**, the **Android SDK** (compileSdk 37.1), and **adb**. See the [README](README.md) and [docs/TECHNICAL.md](docs/TECHNICAL.md) for platform paths (macOS, Linux, Windows).

Install the Android SDK command-line tools, then accept licenses and install at least `platform-tools` and the SDK platform `platforms;android-37.1`. Set `JAVA_HOME` to JDK 17 and `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) to your SDK root.

You only need the **NDK** (`28.2.13676358` for daemons that match the committed binary) when you change `android/app/src/main/native/`. Docker is required to run the native daemon tests the same way CI does.

## Build and test

```bash
# Debug APK
./android/gradlew -p android :app:assembleDebug

# The main checks, from the repo root. CI runs more: see below.
./scripts/check-input-mirror-sync.sh
./android/gradlew -p android test --no-daemon
./android/gradlew -p android lint --no-daemon
docker run --rm --privileged -v "$PWD":/src:ro -w /src gcc@sha256:ae5dd864170e7b0829922d8f25a9bf69443d304ef2b86aef6f86b858a4899779 sh android/app/src/test/native/run.sh
```

CI ([.github/workflows/ci.yml](.github/workflows/ci.yml)) also checks commit messages, the script tests, pack schemas, Spotless, Detekt, the Kover coverage floor, clang-tidy, fuzzing, the Linux NDK rebuild of the daemon, a secrets scan and a release build. To run most of them locally:

```bash
./android/gradlew -p android spotlessCheck detekt koverVerify assembleRelease
node --test .agents/review/scripts/*.test.js
for t in scripts/tests/*.test.sh; do bash "$t"; done
./scripts/validate-packs.sh
```

Install the git hooks once with `scripts/install-hooks.sh` (or `.ps1`). `pre-commit` checks Kotlin style and that a native change ships its rebuilt daemon; `commit-msg` refuses a message that is not a Conventional Commit or that carries AI attribution (it needs `node`). The script tests are bash.

The pre-commit hook's `spotlessCheck` fails inside a linked git worktree (JGit cannot find the repository). Before opening a pull request from a worktree, check your branch out in a normal clone and run `cd android && ./gradlew spotlessCheck` there.

When you change native sources, rebuild and stage the asset in the **same commit**:

```bash
./scripts/build-input-mirror.sh   # or .\scripts\build-input-mirror.ps1 on Windows
./scripts/check-input-mirror-sync.sh
```

Pack authoring: [docs/PACKS.md](docs/PACKS.md). Release process: [docs/RELEASING.md](docs/RELEASING.md).

## Tests with new features

A new feature comes with a unit test. If it touches docking or controllers, it also comes with a device check.

## Device testing

Many behaviours only show up on a Retroid Pocket 6 with stock `PServerBinder`. Debug builds use the application id `com.jessemull.rp6dockdoctor.debug` and the name "RP6 Dock Doctor Debug", so they install beside a release. Each copy runs its own supervisor and daemon, and nothing stops two daemons from grabbing the same pad and hiding the same `/dev/input` nodes. Before docking, uninstall one copy or turn off its master switch.

After installing a **debug** build (`adb install -r` on the APK from `assembleDebug`), run:

```bash
./scripts/device-check.sh all
```

That script prints PASS or FAIL per check. It does not dock the device, bounce Bluetooth, or touch controllers. See [docs/RELEASING.md](docs/RELEASING.md) for how maintainers use it before a release.

Optional: pass `-PforceDock=true` on the Gradle command line to build a debug APK that always reports docked (for handheld-only development). See the [README](README.md) contributor section.

The device tests find a control by its fixed ID, not its words. A control one of them uses gets an ID in `ui/TestIds.kt` and the same one in `scripts/e2e/ids.py`.

## Questions and reviews

Open a [GitHub issue](https://github.com/jessemull/rp6-dock-doctor/issues) for bugs, and for tasks or feature requests use the [task](https://github.com/jessemull/rp6-dock-doctor/issues/new?template=task.yml) template, one task per issue. For how the app behaves on a particular handheld or firmware build, use the [device report](https://github.com/jessemull/rp6-dock-doctor/issues/new?template=device_report.yml) template; confirmed builds go in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md). Security issues belong in [SECURITY.md](SECURITY.md), not a public issue.

Maintainers use the review skills under `.agents/skills/` and `.agents/review/` for thorough audits; you do not need those to contribute a focused fix.

`.claude/skills/` holds a link to each skill, for tools that look there. Add one with a new skill. On Windows, clone with `git config --global core.symlinks true` so the links check out as links.