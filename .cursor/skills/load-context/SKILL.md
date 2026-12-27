---
name: load-context
description: >-
  Load end-to-end context for RP6 Dock Doctor before any work: the docs, the
  review standard, the build and scripts, the manifest, all four Gradle
  modules, and the C daemon, then report what was read and any doc/code
  contradictions. Use at the start of a session, before a review, or when the
  user says load context or get up to speed.
---

# Load Context

Read the whole project before working on it. Agents that skip context make avoidable mistakes: they change a daemon flag on one side only, commit native sources without the rebuilt binary, widen a `/dev/input` node's permissions, or build a root command from unquoted input. This skill is read-only. It changes no files and runs no gates.

## Rules

- Read files **in full** with the Read tool. Do not skim, sample, or rely on search snippets, file names, or memory of a previous session.
- Read in the order below.
- Keep a running list of every file read. If a file is too long to read in one call, read it in ranges until the end.
- Note any place a doc and the code disagree, or two docs disagree. Do not fix it; report it.
- Do not start the task, edit, commit, or run anything beyond the read-only commands listed here. When done, report and wait.

## 1. Project docs

1. `README.md`
2. `docs/TECHNICAL.md`
3. `docs/PROTOCOL.md`
4. `docs/PACKS.md`
5. Every other file in `docs/` (`ls -R docs`), including `docs/schemas/`
6. `android/app/src/main/assets/input_mirror/README.txt`
7. `third-party/*/NOTICE.md`

## 2. Review system

`.cursor/review/REVIEW.md`, `.cursor/review/LEDGER.md`, `.cursor/review/REPORT_TEMPLATE.md`. For the criteria files, read each file's header and criterion IDs (`rg -n '^- \*\*' .cursor/review/criteria/`); read a criteria file in full when the task touches its area, and all of them before a review.

## 3. Agent tooling

The `name` and `description` of every skill in `.cursor/skills/*/SKILL.md`. Read a skill in full only when you use it.

## 4. Build and tooling

`android/settings.gradle`, `android/build.gradle`, every module `build.gradle`, every file in `android/build-logic/`, `android/detekt.yml`, `android/lint.xml`, `android/gradle/libs.versions.toml`, `android/gradle.properties`, `android/gradle/wrapper/gradle-wrapper.properties`, `android/app/proguard-rules.pro` when that file exists (release builds use the default optimize rules when it does not), `.gitignore`, every file in `scripts/` and `scripts/hooks/`, and every file in `.github/` and `infra/` when present.

## 5. Android app

`android/app/src/main/AndroidManifest.xml`, `android/app/src/main/res/xml/`, then every Kotlin file under `android/app/src/main/java/`, then `android/app/src/test/` Kotlin.

## 6. Data, domain, and protocol modules

Every file under `android/data/src/main/`, `android/domain/src/main/`, and `android/protocol/src/main/`, then their tests (including the protocol golden files). Start with `InputMirrorGraph.kt`, `MirrorShell`, `PServerExec.kt`, `PServerShell.kt`, `PrivilegedHookShell.kt`, and `RootMirrorProcessRepository.kt`.

## 7. The C daemon

Every file in `android/app/src/main/native/`, starting with `input_mirror.c`, then `android/app/src/test/native/` (`daemon_test.c`, `run.sh`). Note the committed binary and its hash under `android/app/src/main/assets/input_mirror/`; do not read the ELF.

## 8. Repository state

```bash
git status --short --branch
git log --oneline -10
git config core.hooksPath
command -v docker gh adb
```

## Report

Reply with exactly these sections, then stop and wait:

1. **Read** — counts per group above, and any file you could not read, with the reason. If you skipped anything, say so; do not claim full context.
2. **Project summary** — what the app does, the modules, how a dock event becomes a running daemon, how P1 and P2–P4 are assigned, what runs as root and through what, how the app and daemon talk, and the gates.
3. **Repository state** — branch, ahead or behind, uncommitted changes, whether hooks are installed, and which of Docker, `gh`, and `adb` are available.
4. **Contradictions noticed** — doc versus code or doc versus doc, with `path:line` on both sides. Write `(none noticed)` if there are none.
5. **Ready** — one line: "Context loaded. Waiting for instructions."

Do not propose work, start fixing contradictions, or run gates unless the user asks.
