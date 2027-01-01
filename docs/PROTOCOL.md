# App ↔ daemon protocol

Everything the app and the daemon exchange, in one place. All files live in the app's `filesDir`;
the app chooses every path and passes it on the command line, so none of these names is baked into
the daemon.

The contract is defined once, in the `:protocol` Gradle module (Kotlin), and pinned by golden files in
`android/protocol/src/test/resources/golden/`. The Kotlin tests read all of them but
`hidden-state.txt`, which only the native tests read. The native tests read all of them but
`heartbeat-v1.txt`, which `GoldenFilesTest` only decodes. `mapping-cases.txt` pins what a binding table
does to events rather than a format: `mapping.c` and the app's `BindingSimulator` both run it.
`PROTOCOL_VERSION` is 7; a daemon that writes no `protocol` line is treated as version 1. The daemon
refuses any flag it does not know with exit status 2 (heal mode too), and the app only ever builds flags
of its own protocol version and launches the binary it bundles.

**Handshake.** The heartbeat names the daemon's protocol, heartbeat format, and capabilities. The
app keeps a daemon only when its protocol and heartbeat format match this build. If they do not
match, the supervisor relaunches the bundled daemon once; if the relaunched one still does not
match, it stops forwarding and holds, with a notification and a status message, for the rest of
the process. A matching protocol is protocol 7, which advertises `capture`, `monitor`,
`raw-monitor`, `pads-only`, `add-extra`, `slot-capture`, `slot-mapping` and `arrange`. `rumble` is not
advertised while the fifo command is a stub, and the app sends no rumble commands.

**Command line.** `input_mirror SOURCE TARGET [options]`, where `SOURCE` and `TARGET` are
`/dev/input/eventN` paths. Options:

| Option | Meaning |
|---|---|
| `--home-as-back`, `--select-r1-home`, `--select-l1-back`, `--virtual-mouse` | Starting values of the live options. Used until a config is adopted, and as the fallback when it is unusable. |
| `--nintendo-layout` | The built-in pad is in a Nintendo-layout mode: swap A/B and X/Y on unmapped buttons. Fixed for the daemon's lifetime. |
| `--primary-paused` | Open `SOURCE` but leave it to Android, neither grabbed nor hidden, until an `arrange forward`. If it cannot be opened or is not the expected controller, the daemon runs without it. |
| `--hide-node PATH` (repeatable) | A node to unlink while running and recreate on exit. |
| `--hidden-state-file PATH` | Where the daemon records what it hid (`input_mirror.hidden`), so a crash can be healed. |
| `--config-file PATH` | The live config (`input_mirror.config.json`). |
| `--control-fifo PATH` | The command channel (`input_mirror.ctl`). |
| `--capture-file PATH` | Where capture results are appended (`input_mirror.capture`). |
| `--pid-file PATH`, `--heartbeat-file PATH` | Liveness files (`input_mirror.pid`, `input_mirror.heartbeat`). |
| `--extra-source PATH` | Evdev source for an extra player (P2–P4). Up to three extras. |
| `--slot N` | Slot number (2–4) for the preceding `--extra-source`. Creates virtual **Dock Pad N**. |
| `--extra-hide-node PATH` | Node to hide for that extra slot (repeatable; follows the latest `--extra-source`). |
| `--source-vendor XXXX`, `--source-product XXXX`, `--source-uniq VALUE` | Identity `SOURCE` must still have when it is opened: USB/Bluetooth ids in hex, and the kernel's unique string (compared without case, under 128 bytes). The daemon refuses to grab a node that differs. A node with no unique string, as the firmware's copy of a pad has none, is checked by its ids alone. |
| `--extra-vendor XXXX`, `--extra-product XXXX`, `--extra-uniq VALUE` | The same for the latest `--extra-source`; that slot does not start if it differs. |

The app sends a vendor only together with its product. It omits a blank uniq, and any uniq when
`SOURCE`'s own `/proc/bus/input/devices` entry has none: a firmware twin reports no unique string,
even when the pad behind it has one. A vendor or product
that is not a 16-bit hex number, or a uniq that is too long, refuses the whole launch with exit
status 2.

`input_mirror --no-primary TARGET [options]` runs Players 2–4 without Player 1, for when Controller 1
is not connected. `TARGET` is the built-in pad, opened only to read its vendor for the Dock Pads and
closed again. It takes the extra-player options plus `--hidden-state-file`, `--config-file`,
`--control-fifo`, `--capture-file`, `--pid-file` and `--heartbeat-file`, and refuses the Player 1
options (`--hide-node`, `--primary-paused`, the live options and `--nintendo-layout`). The app starts the full
mode again when Controller 1 arrives, or at the switch back if the Retroid's controls are playing.

`input_mirror --heal --hidden-state-file PATH` is a separate mode: it recreates whatever a dead
daemon left hidden and exits.

`input_mirror --keeper --restore-file PATH --pid-file PATH --heartbeat-file PATH` is the keeper. It
holds no devices and runs from its own copy of the binary (`bin/rp6dd_keeper`) with its own pid and
heartbeat files, so the mirror's liveness checks and stops never see it. The app runs it while any
dock extra is applied and stops it with a signal once they are all restored. It re-reads the restore
plan whenever the file changes, and keeps the last copy when the file disappears. When its heartbeat
has been missing for five beats and the plan file is gone too, the app's data was deleted (an
uninstall or Clear storage), so it replays the last plan it read, replays it again a second later and
then exits. The second pass is for the fan, which the firmware sets itself when the performance mode
changes. A signal, or a missing
heartbeat while the plan is still there, replays nothing.

**Restore plan** (`input_mirror.restore`, in the app's own directory, written by the app). A header
`rp6dd-restore 1`, then one tab-separated line per value: `setprop KEY VALUE`,
`settings NAMESPACE KEY VALUE`, `settings-delete NAMESPACE KEY` or `dnd off`. A header alone means nothing is
pending; the app empties the file, never deletes it. Keys are `[A-Za-z0-9._-]` (not starting with
`-` or `.`), at most 96 characters; namespaces are `system`, `secure` or `global`; values are
printable ASCII, at most 256 characters; at most 16 lines. One bad line, or another format number,
rejects the whole plan. A plan that cannot be opened or read through is not used either, and the
keeper reads it again on its next beat. Each line runs through `execv` of `/system/bin/setprop` or
`/system/bin/settings`, and `dnd off` through `/system/bin/cmd notification set_dnd off`, never a shell.

**Hidden-state file.** A header line `# input_mirror hidden-state 1`, then one line per still-hidden
node: `path maj min twin_vendor_hex mode_octal uid gid selinux_or_-`. Only `/dev/input/eventN` with
input major 13 is restorable. A file with no header is from an older daemon: it is healed as version 1
and rewritten with the header if anything is left. A file whose header names another version is not
healed; it is kept as `input_mirror.hidden.future-<time>` and nothing is restored from it. A file
with a line that cannot be used (unreadable, not an input node, a minor or ownership out of range), or
with more than 64 lines, has its good lines healed and is then kept as
`input_mirror.hidden.corrupt-<time>`.

A node the heal at start cannot restore stays in the file for the life of the new session, alongside
what that session hides, until it comes back or its device is gone. Temporary files left by a killed
write (`input_mirror.hidden.tmp.<pid>`) are removed by the next heal.

**Config file.** JSON, written with temp-file-and-rename:

```json
{
  "generation": 7,
  "home_as_back": true,
  "select_r1_home": false,
  "select_l1_back": false,
  "virtual_mouse": false,
  "mapping": {
    "bindings": [[0, 304, 0, 0, 305, 0], [1, 0, 1, 1, 3, 1]],
    "bindings_2": [[1, 3, 1, 1, 2, 1]],
    "bindings_3": [],
    "bindings_4": [[0, 307, 0, 0, 308, 0]]
  }
}
```

`generation` is required; a document without a non-negative one is ignored. A missing boolean keeps
its running value; a missing `bindings` clears the mapping (see [Known limitations](TECHNICAL.md#known-limitations)). Each binding is
`[source_kind, source_code, source_dir, target_kind, target_code, target_dir]`, where kind is `0` a
button, `1` a whole axis and `2` one half of an axis, codes are evdev `KEY_*`/`ABS_*` numbers, and dir
is `1` or `-1` (ignored for buttons). A row with an unknown kind or an out-of-range code is dropped
on its own.

`bindings` is Player 1's table; `bindings_2` to `bindings_4` are the tables for Dock Pads 2–4, in the
same row format, with the Dock Pad's own codes as targets. A Dock Pad has the standard HID gamepad
layout plus `KEY_HOMEPAGE` and `KEY_BACK`, for buttons mapped to Home and Back (`KEY_HOME` and
`KEY_BACK` on the built-in pad), and `BTN_Z` and `BTN_C`, for buttons mapped to M1 and M2. An unmapped `KEY_HOMEPAGE` from the controller is dropped, so a logo
button that sends it does not go home. The right stick is `ABS_Z`/`ABS_RZ` and the triggers are
`ABS_BRAKE`/`ABS_GAS` (0–1023), with no `ABS_RX`/`ABS_RY`. A pad whose kernel driver reports the right
stick on `ABS_RX`/`ABS_RY` and the triggers on `ABS_Z`/`ABS_RZ` is routed to those codes when it has
no table, and trigger travel is rescaled to the Dock Pad's range. A missing `bindings_N` clears that
slot's table, and a new table releases anything the old one was holding on the Dock Pad. The app
always writes all four keys. The file may be at most 16 KB; a larger one is ignored.

**Control fifo.** The app creates it with `Os.mkfifo` and writes one command per line, non-blocking:

| Command | Effect |
|---|---|
| `reload` | Re-read the config file. |
| `capture button` | Stop forwarding and report the next button press (or trigger pull). |
| `capture stick` | Stop forwarding and report the next two axes moved. |
| `capture press` | Stop forwarding and report every control going down and coming back up, for the app to decide what counts (mapping on release, holding to pause). Renewing it keeps what is held. |
| `capture off` | End the capture step and resume forwarding. |
| `monitor on` / `monitor off` | Echo forwarded events, and the events read from the controller before mapping, into the capture file for the on-device live view and setup navigation. |
| `slot-capture SLOT button\|stick\|press\|off` | The same capture step for Dock Pad `SLOT` (2–4): that pad stops reaching its Dock Pad and its next press is reported in the source pad's codes. Ignored when the slot is not running. |
| `slot-monitor SLOT on\|off` | Echo what Dock Pad `SLOT` sends into the capture file, in the Dock Pad's codes. |
| `add-extra SLOT SOURCE [id VVVV PPPP] [uniq VALUE] [HIDE_NODE ...]` | Start Dock Pad `SLOT` (2–4) from `SOURCE` without a restart, hiding the given nodes. `id` (vendor and product, four hex digits each) and `uniq` are the identity `SOURCE` must still have; fields are separated by spaces, so a value cannot contain one. Ignored when the slot is busy, the identity differs, a path is not `/dev/input/eventN`, or a path is the Player 1 source or the built-in pad. Works in both modes. |
| `arrange forward\|pause P1 P2 P3 P4` | Move the controllers the daemon holds between players, each `/dev/input/eventN`, or `-` for an empty seat. See below. Works in both modes. |
| `rumble SLOT STRONG WEAK DURATION_MS` | Test/injected rumble request (stub: parsed and logged; no `EV_FF` upload yet). The app does not send it today. |

`arrange` states the whole seating. It is carried out only when it names exactly the controllers held
now, in the seats that are filled now, and the config file reads; otherwise nothing changes, and sending
it again is harmless. Players whose controller changes let go of everything they hold, and their capture
and monitor sessions end. The config is re-read in the same step, so a controller and its mapping change
together before the next input event. No Dock Pad is recreated. `forward` plays Player 1 as usual.
`pause` keeps Controller 1 open but gives it back to Android, ungrabbed and no longer hidden, for when
the built-in controls play; its input is discarded, and capture and monitor commands for Player 1 are
ignored. A paused controller that disconnects leaves its seat empty and the daemon running. With no
Controller 1, `forward` is refused.

A command line stays under 512 bytes. The daemon discards a longer one up to its newline, and the
commands after it still run.

A capture or monitor session with no command for 30 s ends on its own, so a crashed wizard or test
view cannot leave the pad mute or keep growing the capture file.

**Heartbeat.** Rewritten in place about once a second while the daemon runs. Line 1 is a
`CLOCK_MONOTONIC` timestamp in milliseconds (`now_ms()` in `evdev.c`). The app judges liveness by it,
against `SystemClock.uptimeMillis()`, the same clock: more than 5 s old, or ahead of it, is stale. The
file's modification time is not used, since the wall clock can change under a running daemon. The
lines after it are `key value` pairs: `format 1`, `protocol 7`, `generation N` (the config the
daemon is actually running, used for the live-option ack),
`capabilities capture monitor raw-monitor pads-only add-extra slot-capture slot-mapping arrange`, and
`players forward|pause P1 P2 P3 P4`, who plays which seat in the form `arrange` takes, which is how an
`arrange` is confirmed. The whole file is at most 384 bytes. Unknown keys are ignored. The
pid file holds the daemon's pid. The daemon deletes both on exit only if they are still its own. If the
heartbeat **path** stays missing for several beats, the daemon shuts itself down (restoring hidden
nodes) — deleting the file is how the owner asks a live daemon to leave.

**Capture file.** One result per line. The daemon only appends, and opens the path again for each write; the app
deletes the file when it is done with it, and moves it away to start another once it has read 256 KB:

- `button CODE` — a key press.
- `axis_button CODE SIGN` — an axis pushed past the threshold in a button step (an analog trigger).
- `stick FIRST SECOND FIRST_SIGN SECOND_SIGN` — the two axes moved in a stick step, in order.
- `down button CODE` / `up button CODE` — a key pressed or let go in a press step (repeats are not reported).
- `down axis CODE SIGN` / `up axis CODE SIGN` — an axis pushed past the threshold one way in a press step, and back under a quarter of its travel (or pushed the other way).
- `out TYPE CODE VALUE` — a forwarded event while monitor mode is on (decimal evdev fields).
- `rest CODE VALUE` — where an absolute axis of the controller rested when it was grabbed, one line per axis, written on every `monitor on` / `slot-monitor SLOT on`. An axis is only echoed when it changes, so the test view needs this to tell a movement from rest.
- `in TYPE CODE VALUE` — an event as read from the controller, before mapping, while monitor mode is on. The setup screen navigates from these, so a remap being edited cannot break navigation.

While monitor mode is on, a press the mapping turns into Home (`KEY_HOME`, `KEY_HOMEPAGE` or `BTN_MODE`)
or Back (`KEY_BACK`) is echoed as `out` but not sent to the target. Its release is not held back, though
like any shared button it is sent only once no other control holds the same one. The Select + R1 hold
does nothing either while Player 1 is monitored.

Why the config is pushed over a fifo instead of restarting the daemon, and how the supervisor waits
for the generation echo, is in [Changing a setting without restarting](TECHNICAL.md#changing-a-setting-without-restarting).
What each stored file's version header means across upgrades is in
[Stored state and versions](TECHNICAL.md#stored-state-and-versions).
