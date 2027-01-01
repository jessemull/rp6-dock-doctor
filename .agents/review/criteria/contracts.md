# Contracts and integration (CON)

**Review kinds:** pr, repo
**Applies when:** any exported symbol, constant, CLI flag, file format, pack field, preference key, device identity, or script pair is added, changed, renamed, or deleted.
**Policy:** `docs/PROTOCOL.md`, `docs/TECHNICAL.md` (Retroid Pocket 6 notes), `docs/PACKS.md`.

## How to review

For every changed or deleted name, search the whole repository and the docs, record the search, and read each hit:

```bash
rg -n "<name>" --hidden -g '!**/build/**' -g '!.gradle/**'
```

Contracts a reviewer must trace on both sides. The Kotlin side of the app ↔ daemon contract is `android/protocol`, pinned by the golden files in `android/protocol/src/test/resources/golden/` that the Kotlin and native tests both read:

- Protocol version and capabilities: `Protocol.kt` and `Heartbeat.kt`, `INPUT_MIRROR_PROTOCOL_VERSION` in `input_mirror.c`.
- Daemon command line, including keeper, heal and pads-only modes: `DaemonArgs.kt`, parsed in `args.c`, documented in the PROTOCOL options table. `:data` fills it in (`RootMirrorProcessRepository`, `InputMirrorFiles`, `ExtrasKeeper`).
- Config JSON (`input_mirror.config.json`): `DaemonConfig.kt`, written by the app (temp file then rename), parsed in `config.c`.
- Control fifo commands: every subclass of `ControlCommand` (reload, the capture steps, monitor on and off, add-extra, slot-capture, slot-monitor), parsed in `control.c`.
- Heartbeat lines (`CLOCK_MONOTONIC` ms, `generation N`, protocol and capability lines), capture-file lines (presses, `rest`, `in`, `out`), and the pid file.
- Hidden-state file: written and read by `hide_nodes.c`.
- Restore plan: `RestorePlan.kt`, written by `SystemExtrasRestoreStore`, replayed as root by `restore_plan.c` (`setprop`, `settings` and `cmd notification set_dnd` commands).
- Pack JSON: `assets/packs/**` versus `PackLoader`, `docs/PACKS.md` and `docs/schemas/`.
- Virtual pad identity: name `Dock Pad N` and vendor `0x2323`, in `multi_pad.c`, `SlotAssigner.isOwnVirtualDockPad`, and the TECHNICAL RP6 notes.
- Persisted preferences and stored profiles (`known_bt_pads`, mapping and profile codecs).
- Script pairs: `build-input-mirror.sh`/`.ps1`, `check-input-mirror-sync.sh`/`.ps1`, `refresh-gamecontrollerdb.sh`/`.ps1`.
- R8 keep rules that name classes or members, if a `proguard-rules.pro` is added (there is none today).

## Criteria

- **CON-01** (MUST) Every changed or removed symbol, constant, or format has all its users found and updated. Verify: the repo-wide search with hits recorded.
- **CON-02** (MUST) Deleted or renamed files and symbols leave no stale references in code, tests, scripts, docs, R8 keep rules, or the hooks. Verify: search the old name and the old path.
- **CON-03** (MUST) Daemon command-line flags are identical in `DaemonArgs.kt`, where `args.c` parses them, and in the PROTOCOL options table. Verify: read all three side by side.
- **CON-04** (MUST) Config JSON keys, types, and ranges are identical in `DaemonConfig`, `config.c`, and the PROTOCOL config section, including what a missing key means. Verify: read all three.
- **CON-05** (MUST) Fifo commands, heartbeat lines, capture lines, and hidden-state lines are identical on both sides and in the docs. Verify: read the writer and the reader of each.
- **CON-06** (MUST) Pack JSON fields match `PackLoader` and `docs/PACKS.md`, and unknown or missing fields behave as documented. Verify: read the loader against each changed pack.
- **CON-07** (MUST) Virtual pad identity (`Dock Pad N`, vendor `0x2323`) is identical in the daemon, the slot assigner, and the docs, so the app never mirrors its own virtual pads. Verify: search `2323` and `Dock Pad`.
- **CON-08** (SHOULD) Sibling scripts stay in parity: a change to one of a `.sh`/`.ps1` pair is made to the other, or the difference is stated. Verify: diff the pair.
- **CON-09** (MUST) A change to a persisted format (preferences, stored profiles or mappings, hidden-state file) keeps old data loading or migrates it, and is called out. Verify: load path for the old shape, and the migration test.
- **CON-10** (SHOULD) Firmware-facing constants (RP6 vendor `0x2022`, product `0x3001`, PServer transaction code, setprop names) are not changed without device evidence recorded in the PR. Verify: read the PR body and `docs/TECHNICAL.md`.

## Automatic-fail signals

- A flag, key, command, or line format changed on one side of the app ↔ daemon boundary only.
- A stale reference to a deleted class in an R8 keep rule or a doc.
- A persisted format change that drops existing users' data.
