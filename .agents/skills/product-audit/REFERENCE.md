# Product Audit reference

## Partitions

One subagent each. Every partition traces its features through UI, domain, data, the service, and the daemon where they apply.

1. **Dock and controller mode.** The Use Retroid's Controls When Docked setting, the per-dock switch (notification action, Quick Settings tile, Dock tab), Dock Status line, Turn Off, display connect and disconnect handling and their delays.
2. **Controllers.** Slots 1–4, assignment, same-name tags, Players 2–4 with and without Controller 1, joining pads (`add-extra`), Dock Pads, Map, button fixes, buttons mapped to Home or Back, SDL profiles, the Built-In Controller picker, and the Gestures tab's shortcuts (Home as Back, the Select+L1 and Select+R1 holds, Virtual Mouse).
3. **Auto-Close and hooks.** Any installed-app selection, closing chosen apps, reopening only the app that was on screen, real dock and undock edges.
4. **Extras and the keeper.** Dock extras (Extras tab and Settings → Advanced), baselines, restore on undock and on start, `requiresPresentProp`, the uninstall keeper and its restore plan.
5. **Setup, Settings, Help.** The setup wizard (device check, play-with question, controllers, finish), Settings sections, Reset Everything, Share Report, Help pages, notifications and their channels.
6. **Daemon and supervisor.** Launch, handshake and capabilities, heartbeat and liveness, live config and generation ack, capture and monitor, hide and heal of `/dev/input` nodes, crash and restart, protocol goldens.
7. **Bluetooth and recovery.** The adapter bounce, its limits, interrupted bounces, reconnect of assigned pads.

## Trace questions

For each feature:

- Does the UI invoke the intended action, and does the right value reach the right implementation?
- Is it persisted and restored correctly, including across the settings migration?
- Is the implementation real, or a stub, a no-op, or a value saved but never read?
- Does the native side really do the operation, and is the result reported accurately?
- Does the UI reflect the real state (daemon, hardware), or a cached guess?
- What happens after an app restart, a daemon restart, sleep and wake, and a controller reconnect?
- What happens when permission or the privileged service is missing, or the operation fails?
- Is the control enabled only when it can work, and does it say why when it cannot?
- Can the user recover without adb?

Also look for: hardcoded lists users cannot extend, actions that fail silently, notifications offering unavailable actions, workflows that need undocumented steps, stale state after lifecycle events, and UI that exposes an internal concept the user does not have.

## Cross-layer consistency

Compare, following data flow rather than matching strings:

- UI labels, Help text, README and CHANGELOG against what the code does.
- ViewModel and domain rules against each other.
- Preference keys and defaults on every side that reads them.
- Kotlin `:protocol` against the daemon's parser (flags, config keys, fifo commands, capabilities, file formats).
- Notification actions and the Quick Settings tile against the Dock tab.
- Pack JSON against the loader and the manifest `<queries>`.
- Tests against the behaviour they claim to cover.

## Recovery questions

For each operation that changes system or hardware state (hiding nodes, grabbing devices, dock extras, setprop and settings writes, hooks and force-stops, the Bluetooth bounce, Dock Pads):

- What if it fails halfway, or the app is force-stopped, or the daemon dies, or the device disconnects?
- Is the previous state restored, and is the rollback idempotent and safe to run twice?
- What happens on uninstall or Clear storage while it is applied?
- Does the user get an accurate status, and can they recover by hand?

### RP6 risk areas to cover explicitly

- PServer commands: quoting, the ~250-byte limit, timeouts, the unsupported and access-denied paths.
- `/dev/input` hide and restore: owner, mode and SELinux label restored; only evdev nodes touched; heal after a crash.
- The uninstall keeper: replays only when the app's data is gone; never while the app is alive.
- The Bluetooth bounce drops every Bluetooth device; it must respect the controller choice and its limits.
- Settings migration (schema 3) and settings from a newer version.
- Two installed copies (debug and release) never stop or hide each other's daemon or files.
- Logs and Share Report never show an unmasked Bluetooth address or serial.
- Removed features stay fully removed: no rumble control in the UI, and the daemon does not advertise `rumble`.
- Auto-Close never offers system apps, the home screen, or the app itself.
- TalkBack: tabs, switches, and menus announce correctly.

## Test quality

Say what the existing tests prove. Call out tests that only assert calls, mock the thing under test, pass with the feature stubbed, or encode outdated behaviour, and name critical features with no meaningful test. There are no instrumentation tests; say what that leaves unproven.

## Finding statuses

For earlier findings:

| Status | Meaning |
|---|---|
| `VERIFIED_FIXED` | Resolved, with evidence that confirms it |
| `CODE_FIXED_UNVERIFIED` | A fix exists, but the behaviour has not been verified |
| `PARTIALLY_FIXED` | Important parts remain |
| `STILL_OPEN` | The defect remains |
| `REGRESSION` | A fixed defect has returned |
| `SUPERSEDED` | No longer relevant because the feature intentionally changed |
| `ACCEPTED_LIMITATION` | Kept on purpose, with a recorded reason (see the decisions log) |
| `CANNOT_VERIFY` | Not enough evidence |

## Evidence levels

`HARDWARE_VERIFIED` (on a Retroid Pocket 6), `INTEGRATION_VERIFIED`, `UNIT_VERIFIED`, `STATICALLY_INSPECTED`, `UNVERIFIED`. Name the build and date for hardware evidence.

## Classification

Functional: `WORKING`, `PARTIAL`, `BROKEN`, `STUB`, `INCONSISTENT`, `MISLEADING`, `UNVERIFIED`, `INTENTIONALLY_LIMITED`.

Safety: `DEFECT`, `MISSING_SAFEGUARD`, `RECOVERY_GAP`, `ACCEPTED_TRADEOFF`.

Severity: **P0** data loss, a device left unsafe or modified, or a fundamental product failure. **P1** core feature broken or seriously misleading, or unreliable in normal use. **P2** incomplete feature, degraded workflow, or a real reliability risk. **P3** minor consistency or polish.

## Finding format

1. ID (`F-NN`, continuing the registry)
2. Title
3. Classification and severity
4. Feature or subsystem
5. User impact
6. Expected behaviour
7. Actual behaviour
8. Evidence, with `path:line` and symbols
9. Reproduction or verification steps
10. Why earlier reviews missed it
11. Recommended remediation
12. Acceptance criteria
13. Required tests
14. Evidence level

Keep defects and optional enhancements apart. Do not list speculative improvements as findings.

## Report files

Under `audit/runs/YYYY-MM-DD-<short-sha>/`:

- `EXECUTIVE_SUMMARY.md`: baseline, critical risks, product completeness, operational reliability, hardware limits, progress since the last run, final assessment.
- `PRODUCT_FEATURE_INVENTORY.md`: every feature, its path through the layers, status, and evidence level.
- `PRODUCT_COMPLETENESS_FINDINGS.md`: the findings, in the finding format.
- `CROSS_LAYER_CONSISTENCY.md`: contradictions between layers.
- `OPERATIONAL_SAFETY.md`: privileged operations, daemon, hardware, recovery, observability.
- `FEATURE_VERIFICATION_MATRIX.md`: what was tested, how, and what remains unverified, with owner-run steps.
- `HISTORICAL_COMPARISON.md`: every earlier finding with its original severity, current status, and evidence; new findings; regressions.
- `REMEDIATION_PLAN.md`: phased fixes, broken promises and safety first, each with the change, dependencies, risks, tests, and acceptance criteria.

Then update `audit/README.md`: the finding registry (ID, title, severity, status, run last checked) and any new product decisions the owner made during the run.

## Final assessment

1. Is the product functionally complete relative to its documented promises?
2. Which features are broken, partial, stubbed, or misleading?
3. Are there contradictions between layers?
4. Are privileged operations and hardware interactions safe and recoverable?
5. Are the tests meaningful and sufficient for the features that matter?
6. What improved since the last audit?
7. What remains unresolved?
8. What new issues were found?
9. What must be fixed before the next release?
10. What should be improved longer term?
11. What could not be verified, and what would it take?

For architecture, repository and release questions, cite the `repo-review` report used.
