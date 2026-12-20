# Shizuku and adb shell: a reduced mode (research)

> **Status: research only.** Nothing here is implemented. The app still needs the firmware's
> PServerBinder service. This note records what a backend running as the shell user (through
> [Shizuku](https://shizuku.rikka.app/) or a plain `adb shell`) could do on this firmware, so a
> later change can start from facts.

## Why consider it

PServerBinder runs commands as root, and only stock Retroid firmware has it. Custom ROMs remove it,
and a firmware update could lock it down (see [COMPATIBILITY.md](COMPATIBILITY.md)). Shizuku runs a
helper as uid 2000 (`shell`), started once from wireless debugging. It is available on any build
with developer options. If the shell user can do enough of the job, the app could offer a reduced
mode when PServer is missing.

## What was checked

These checks used `adb shell` on a Retroid Pocket 6, firmware `RP6_V1.0.0.406_20260616_145755DE_user`
(Android 13, SDK 33). They were all read-only, except for a throwaway settings key that was written
and then deleted. Shizuku's server runs as the same uid and SELinux domain as `adb shell`
(`u:r:shell:s0`), so these results should carry over. That still needs to be confirmed with a
running Shizuku.

- **`id`.** `uid=2000(shell)`, with supplementary groups that include `1004(input)` and `3011(uhid)`.
  The context is `u:r:shell:s0`.
- **`/dev/input/event*`.** `crw-rw-rw- root input u:object_r:input_device:s0`, and every node
  could be opened for reading. The world-writable mode may be specific to this build. Access does
  not depend on it, because shell is in the `input` group anyway.
- **`/dev/uinput`.** `crw-rw-rw- uhid uhid u:object_r:uhid_device:s0`, writable by shell.
- **`/proc/bus/input/devices`.** Readable.
- **Settings.** `settings put system …` and `settings put secure …` both succeeded, and the keys
  were deleted again.
- **Changing a node.** `chmod 000 /dev/input/event0` failed with "Operation not permitted". The
  nodes and `/dev` are owned by root.
- **`getenforce`.** Permission denied, so the SELinux mode cannot be read as shell.

## What a shell-uid backend could do

- **Read the pads.** It could open `/dev/input/eventN` and read events, which is the mirror's
  source side.
- **Write to the built-in pad.** Writing events to the target node needs write access. This
  firmware grants it by mode; a build with the stock `0660 root:input` would grant it by group.
- **Create virtual pads.** `/dev/uinput` is writable, so the extra Players 2–4 pads could be
  created.
- **Grab the source.** `EVIOCGRAB` only needs an open fd, so taking the external pad away from
  other readers should work. This was not tried, because a stuck grab takes the pad away until the
  process exits.
- **Write settings.** It could make `settings put` changes for system, secure and global, which is
  enough for the settings-based extras (rotation, screen timeout). Each extra in the device pack
  still has to be checked one by one.
- **Restart emulators.** `am force-stop` and `monkey -p`, used by the emulator restart hooks, are
  allowed for shell.
- **Run the daemon.** The C daemon could run as shell if it is started from the Shizuku process.
  Hiding the pad would then be skipped or replaced, as below.

## What still needs root

- **Hiding the external pad.** The daemon hides the source by unlinking its `/dev/input` node, so
  Android drops it from the device list. Unlinking, `chmod` and `chown` on nodes under `/dev`
  all need root, and shell got "Operation not permitted". Without hiding, Android and games see
  both the external pad and the mirrored built-in pad. An exclusive grab stops the external pad's
  events from reaching anyone else, but the device is still listed.
- **Reapplying the hide on reconnect.** Hidden-node durability depends on the same root
  operations.
- **System properties.** `setprop` for non-`debug.*` properties, and the root-only extras such as
  Performance Fan Mode and Gamepad Takeover, if they go through properties or sysfs.
- **PServer itself.** PServer is the root channel. Nothing reachable from shell replaces it.

## Open questions before any code

- Whether games and emulators pick the right pad when the external one is grabbed but still
  listed. If they bind to the first gamepad they see, a reduced mode without hiding may not help.
- Whether Shizuku's server process is allowed to exec an app-shipped binary from the app's data
  directory, or whether the daemon has to be copied to `/data/local/tmp`.
- How the app should tell the user that the mode is reduced, and that Shizuku has to be started
  again after each reboot unless the device is rooted.
- Whether other Retroid builds keep `/dev/input` at `0666` or go back to `0660 root:input`. Shell
  works either way. Only the app's own uid would be affected, and it is not in `input` in either
  case.
