# Logic and correctness (COR)

**Review kinds:** pr, repo
**Applies when:** any Kotlin, C, script, or workflow logic is in scope.
**Policy:** `docs/TECHNICAL.md`.

## How to review

For each changed function, branch, or script step, write down its inputs (the input device list, evdev ids, `stableId`s, settings, pack JSON, heartbeat and pid contents, PServer output, dock state) and walk each branch with normal, empty, boundary, and invalid values. Compare old and new behavior line by line. Read whole files: most bugs here live in the interaction between the supervisor's tick, the slot assigner, and the daemon.

The supervisor and the daemon are state machines (docked/undocked, starting/running/healing, config generation pushed/echoed/held). A transition that skips, repeats, or sticks is a bug even when each line looks fine.

## Criteria

- **COR-01** (MUST) Conditions are correct: comparison direction, negation, `&&`/`||`/`?:` precedence, and no flipped literals. Verify: re-derive each changed condition from the intended behavior.
- **COR-02** (MUST) Boundaries are handled: zero, one, and more than four external pads; an empty device list; P1 present with no extras; twin devices with the same vendor and product (the RP6 cases in `AndroidInputDeviceRepositoryTest.kt`). Verify: walk each loop and slot assignment with those inputs.
- **COR-03** (MUST) Absent and invalid values are handled where they occur: null `stableId` or `uniq`, unreadable files, blank PServer output (it returns only the first line and no exit code), malformed pack JSON, a stale heartbeat. Verify: trace each value to its source.
- **COR-04** (SHOULD) Time logic is correct: units match (ms vs s), `elapsedRealtime` vs wall clock across reboots, the 5 s heartbeat staleness, boot grace, `MIN_INTERVAL_MS`, and capture timeouts agree with each other. Verify: read every duration constant and clock call in scope.
- **COR-05** (MUST) Control flow is intended: early returns and removed branches do not strand a hidden node, a running daemon, or a half-applied setting. Verify: trace every exit of each changed function and the state it leaves.
- **COR-06** (MUST) Devices are identified by stable identity (`stableId`, descriptor, `EVIOCGID`), never by `/dev/input/eventN` or list position alone, because event numbers are recycled on reconnect. Verify: follow each device reference from discovery to use.
- **COR-07** (MUST) Dock and undock transitions are complete: docking starts mirroring only for configured pads, undocking stops it and restores everything, and repeated or rapid dock events do not double-start or leave a daemon running. Verify: enumerate the transitions in `InputMirrorSupervisorService` and `ModeController`.
- **COR-08** (SHOULD) Fallbacks do not hide wrong inputs: `?:`, `orEmpty()`, `getOrNull()`, and `runCatching {}.getOrDefault` do not turn a broken configuration into silent success. Verify: list each fallback and what triggers it.
- **COR-09** (SHOULD) Re-running is safe: supervisor ticks repeat, `--heal` runs twice, `remember()` and settings writes are idempotent, scripts can be re-run. Verify: reason through a second run with the state the first left.
- **COR-10** (MUST) The change does what its commits and PR say and nothing they do not say. Verify: compare the description and commit messages with the full diff.

## Automatic-fail signals

- A condition whose truth table contradicts the stated intent.
- Device identity taken from an event number that can be recycled.
- A transition that leaves a controller hidden or a daemon running after undock.
