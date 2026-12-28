# Root boundary and shell (ROOT)

**Review kinds:** pr, repo
**Applies when:** always. Every app on the RP6 can call the vendor's `PServerBinder`, so anything this app runs as root is a capability it hands the user's device; every change that reaches a root shell, a device node, a setprop, or a settings key is in scope.
**Policy:** `docs/TECHNICAL.md` (Running without root, Hiding the external controller), `docs/PACKS.md`.

Related: native memory safety is in [native.md](native.md), secrets in [security.md](security.md).

## How to review

List every string that reaches `MirrorShell.exec`/`read`, `PServerShell`, `PServerExec.executeAsRoot`, `PrivilegedHookShell`, or the daemon launcher script, and trace each interpolated value back to its source. Then list every file the root side reads, writes, executes, or chmods, and every device node it touches.

```bash
rg -n "\.exec\(|\.read\(|\.readFirstLine\(|launchDaemon\(|executeAsRoot\(|transact\(" android --glob '!**/test/**'
rg -n "chmod|mknod|unlink|link\(|setxattr|0666|0777|setReadable\(true, false\)|setWritable|setExecutable" android
```

## Criteria

- **ROOT-01** (MUST) Every value interpolated into a root shell command is a compile-time constant or passed through `shellQuote()`; no data reaches `$()`, backticks, `;`, `|`, or redirections unquoted. Verify: the first search, reading each call site and its inputs.
- **ROOT-02** (MUST) A new root capability (a new command, a new path written or executed as root, a new setprop or settings key, a new device-node operation) is documented in `docs/TECHNICAL.md` and in the README's root section. Verify: compare new commands with both docs.
- **ROOT-03** (MUST) Pack JSON can only trigger action types listed in `android/app/src/main/assets/packs/hooks/actions.json`, and only setprops and settings the device pack permits; no free-form shell from JSON. Verify: `PackLoader.kt`, `HookRunner.kt`, `PrivilegedHookShell.kt`, and the pack diffs.
- **ROOT-04** (MUST) Everything executed or read as root comes from the app's private `filesDir`, and the daemon binary is hash-checked against the bundled asset before launch (`InputMirrorFiles.kt`). Nothing runs as root from external storage, `/sdcard`, `/data/local/tmp`, or any path another app can write. Verify: trace the launcher script and binary paths.
- **ROOT-05** (MUST) Root never leaves permissions wider than it found them: a recreated `/dev/input` node gets the mode, owner, and label it had before it was hidden (or `0660 root:input`), and nothing outside the app's directory is made world-writable. Verify: the second search and `hide_nodes.c`.
- **ROOT-06** (MUST) Paths acted on as root are validated: hidden-state lines must name an evdev node (major 13) under `/dev/input`, and no path read from a file, JSON, or another process is unlinked, linked, or recreated without that check. Verify: the validation in `hide_nodes.c` and its tests in `daemon_test.c`.
- **ROOT-07** (SHOULD) PServer transactions stay serialized process-wide (`PServerExec` `transactLock`), and no root call runs on the main thread. Verify: read the lock and every caller's dispatcher.
- **ROOT-08** (SHOULD) Root output parsing tolerates PServer returning only the first stdout line and no exit code: status uses tokens, full output is staged through files and read back. Verify: read each new `read` caller.
- **ROOT-09** (MUST) No root side effect reaches anything the user did not configure: only allowlisted pads, only permitted props and settings, and system extras are restored on undock (`SystemExtrasRestoreStore`). Verify: trace each side effect to its allowlist.
- **ROOT-10** (SHOULD) Files the root side stages (`pserver_read_*.out`, temp scripts) are removed after use and cannot accumulate. Verify: read the cleanup for each staged file.

## Automatic-fail signals

- An unquoted value from a device name, file, pack, or setting inside a root command.
- A root operation that makes a device node or file more permissive than before.
- Root executing anything from a path another app can write.
