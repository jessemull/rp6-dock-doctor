input_mirror is the native daemon, built for arm64-v8a from android/app/src/main/native/.
It is tracked in git on purpose, so building the app needs no NDK.

Rebuild it from the repository root whenever a native source changes, with
scripts/build-input-mirror.sh or scripts/build-input-mirror.ps1, and commit the
binary in the same commit. Those scripts write input_mirror.sha256 (the ELF) and
input_mirror.sources.sha256 (a content hash of the native sources).
scripts/check-input-mirror-sync.sh and scripts/check-input-mirror-sync.ps1 check both.

The pre-commit hook is scripts/hooks/pre-commit. Install it with
scripts/install-hooks.sh or scripts/install-hooks.ps1, which set core.hooksPath
to scripts/hooks. When native
sources are staged, the hook requires the rebuilt ELF, input_mirror.sha256, and
input_mirror.sources.sha256 to be staged too. It checks the staged ELF against
input_mirror.sha256 and the staged native sources against input_mirror.sources.sha256.
