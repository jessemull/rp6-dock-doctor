---
name: product-audit
description: >-
  Recurring product-integrity and operational-safety audit for RP6 Dock Doctor:
  re-checks every earlier finding, inventories and traces every feature end to
  end, reviews privileged operations and failure recovery, verifies on the
  Retroid where allowed, and writes a dated run under audit/. Use when the user
  asks for a product audit, a release-readiness check of features, or to
  re-validate fixes from an earlier audit.
disable-model-invocation: true
---

# Product Audit

The central question: **does every feature the user sees, configures, or relies on do what the product says, end to end, and can the user always recover?**

This audit covers product integrity and operational safety. Architecture, tooling, dependencies, docs, CI and release mechanics belong to `repo-review`; take those findings from its latest report (`.review/repo-<sha>/REPORT.md`) instead of re-auditing them, and say which report you used.

A feature is not complete because its code exists. A successful return value does not prove the side effect happened. A test that mocks the implementation does not prove the hardware works.

## Rules

- **No fixes.** Do not change product code, docs, or settings. Do not remove features or disable controls. Write only under `audit/`.
- **`audit/` is local.** It is gitignored. Never stage, commit, or push anything under it.
- **Never claim hardware verification without the hardware.** Use the evidence levels in [REFERENCE.md](REFERENCE.md#evidence-levels).
- **Device access.** Reading from the Retroid over adb (screenshots, `dumpsys`, logcat, `run-as` reads, UI dumps) is allowed. Anything that changes device state (installing, tapping controls that change settings, Turn Off, Reset Everything, Bluetooth, killing processes) needs the owner's explicit OK first, per action or per agreed batch.
- **Product decisions are not defects.** Read the decisions log in `audit/README.md`. Behaviour it records is `ACCEPTED_LIMITATION` unless the implementation contradicts the decision.
- **Do not inflate.** A finding needs evidence. If it cannot be proven, mark it `UNVERIFIED` and say what evidence is missing.
- **Immediate safety issues** (a device left modified, a controller left hidden, data loss) go at the top of the executive summary with a recommended containment. Still do not fix them.

## Workflow

```
- [ ] 0. Context
- [ ] 1. Baseline
- [ ] 2. Re-check every earlier finding
- [ ] 3. Inventory and trace features (partitioned)
- [ ] 4. Operational safety and recovery
- [ ] 5. Device verification
- [ ] 6. Fresh-context verifier
- [ ] 7. Reports and final assessment
```

### 0. Context

Run the `load-context` skill. Then read `audit/README.md` (decisions log, finding registry), every earlier run under `audit/runs/`, `CHANGELOG.md`, `docs/FOLLOW_UPS.md`, `docs/DEVICE_TESTING.md`, `docs/COMPATIBILITY.md`, and the latest `repo-review` report.

If `audit/` still has reports at its top level from before runs existed, move them unchanged into `audit/runs/<date>-<commit>/` using the date and commit they record, and note the move. Never edit an earlier run.

### 1. Baseline

Record in the run's `EXECUTIVE_SUMMARY.md`: date, branch, HEAD commit, latest tag and how far HEAD is from it, clean or dirty tree (list uncommitted changes), the build installed on the Retroid (`dumpsys package` version and update time), and whether `./android/gradlew -p android assembleDebug` succeeds.

Keep four things apart: the working tree, the committed branch, the latest tag, and the build on the device. Never attribute a defect to a version that does not contain it.

### 2. Re-check every earlier finding

For each finding in the registry and in earlier runs: find the original evidence, inspect the current code, re-test where possible, check the fix did not break something nearby, and assign a status from [REFERENCE.md](REFERENCE.md#finding-statuses). Changed code or a new test is not proof of a fix.

### 3. Inventory and trace features

Build the inventory from the UI and the source, not from the README. Then trace each feature through every layer it touches (Compose, ViewModel, use case, repository, preferences, service, daemon command, native code, the observable result) and answer the trace questions in [REFERENCE.md](REFERENCE.md#trace-questions).

Partition by feature, not by file, and run one subagent per partition in parallel. Start from the partitions in [REFERENCE.md](REFERENCE.md#partitions); split any that are too big. Each subagent returns its inventory rows, traces, and candidate findings in the finding format. Merge them, then look across partitions for contradictions (the cross-layer list in REFERENCE.md).

### 4. Operational safety and recovery

For every operation that changes system or hardware state, answer the recovery questions in [REFERENCE.md](REFERENCE.md#recovery-questions). Read the native code, not only its Kotlin wrapper. Cover the RP6 risk areas listed there explicitly.

### 5. Device verification

Agree a test batch with the owner, then exercise what can be automated over adb. Use the manual checks in `docs/DEVICE_TESTING.md` and the results in `docs/COMPATIBILITY.md` as hardware evidence, with their dates and builds. Docking, real controllers, and Bluetooth drops need the owner present; list them as owner-run checks with exact steps rather than skipping them.

### 6. Fresh-context verifier

Launch a subagent that has not seen the audit. Give it every P0/P1 finding and a sample of at least 20% of the features marked `WORKING`, and ask it to confirm or refute each from the code and evidence alone. Record disagreements and resolve them before writing the reports.

### 7. Reports and final assessment

Write the run under `audit/runs/YYYY-MM-DD-<short-sha>/` with the files listed in [REFERENCE.md](REFERENCE.md#report-files), and update the finding registry in `audit/README.md` (new IDs, status changes). Finding IDs are stable across runs: continue the `F-NN` sequence and never reuse an ID.

End the executive summary with answers to the final-assessment questions in [REFERENCE.md](REFERENCE.md#final-assessment). Do not give a grade without the evidence behind it, and do not call the audit exhaustive.

## Additional resources

- Checklists, partitions, statuses, finding format, report files: [REFERENCE.md](REFERENCE.md)
