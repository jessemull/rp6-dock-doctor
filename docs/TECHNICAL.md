# Technical notes

Design detail, platform behaviour and build instructions. The [README](../README.md) covers
what the app does; this covers how, and why it is built the way it is.

## Architecture

Android multi-module project under `android/`:

- **`:app`** — Compose UI, the foreground supervisor service, the boot receiver
- **`:data`** — repositories, the privileged shell (`PServerShell`/`PServerExec`), device resolution
- **`:domain`** — pure Kotlin use cases, models, interfaces, and the supervisor state machine
  (`domain/supervisor`). `InputMirrorSupervisorService` is only its Android shell: notification,
  toasts, the listeners that wake it, and one coroutine scope for all of it.
- **`:protocol`** — pure Kotlin app ↔ daemon contract (flags, config, heartbeat, control commands,
  hidden-state), pinned by golden files the native tests also read

Dependency direction is `app -> data -> domain`, with `data -> protocol`. `:domain` and `:protocol`
depend on nothing else in the project.

`MainApplication` owns the one `InputMirrorGraph` for the process. The service, the tile and the
view-model factories take it from there and pass it through constructors; composables never touch
it. Turn Off, Reset and the daemon lock they share with the supervisor tick are use cases in
`domain/usecase`.

Each rail pane has its own file (`DockPane.kt`, `SettingsPane.kt`, …); Help is split into the
navigation in `HelpPane.kt`, shared parts in `HelpParts.kt`, and one file per topic group.
Slot labels and Controllers
name backfill live in pure helpers so they can be tested on the JVM.

Colours come from `MaterialTheme.colorScheme`, plus `MaterialTheme.dockColors` for the status and
focus tokens Material has no slot for; only `ui/theme/Theme.kt` sees the raw
palettes, one dark and one light. `DockDoctorTheme` follows Android's setting. The activity handles `uiMode`
itself, so anything outside Compose has to be repainted when it changes: the window background in
`MainActivity` and the platform fields in `NumberValueRow` and `RenameDialog`. Gamepad
plumbing between `MainActivity` and composables (right-stick scroll, window focus, pad presses)
goes through `LocalGamepadBridge`. View models are built with `viewModelFactory` and take their
dispatchers as constructor parameters so tests can swap them.

On-screen and notification text lives in `app/src/main/res/values/strings.xml`, including the
failure wording in `UserMessages.kt`. Diagnostics reports, logs, the button names (`roleLabel`) and the
notices Press to Map shows when it refuses a press (`MappingWizard`) stay in English; the last two are in
`:domain`, which has no Android resources. Settings rows
announce as switches with their on/off state; icons that sit beside their own text label have no
content description, so a screen reader does not say the label twice.

Shared test fakes live in test fixtures: `domain/src/testFixtures` (`java-test-fixtures`) and
`data/src/testFixtures` (AGP `testFixtures`), for example `RecordingShell`,
`MemorySharedPreferences` and `FakeMirrorRuntimeRepository`. Fakes that model one test's device
behaviour, such as `ScriptedShell`, stay with that test.

`PanePreviews.kt` holds `@Preview`s of the main panes. `PaneScreenshotTest` renders them with
Roborazzi under Robolectric native graphics at `w640dp-h1000dp-port-night-mdpi`, tall enough for a whole pane, and again in light. `SetupScreenshotTest`
and `ControllerSetupScreenTest` render the controller setup screens the same way, and `ThemeScreenshotTest` changes the theme with a screen open. All their goldens live in
`android/app/src/test/screenshots/`. `./gradlew test` composes these screens without capturing or comparing images;
`./gradlew :app:recordRoborazziDebug` rewrites the goldens and `:app:verifyRoborazziDebug` compares.
CI runs the compare in its own non-blocking job because the goldens are recorded on macOS.

The mirroring itself is a small native C binary, [`input_mirror.c`](../android/app/src/main/native/input_mirror.c),
shipped as an app asset:

1. Opens the **source** (external controller) read-only and grabs it exclusively (`EVIOCGRAB`) so its
   input no longer reaches the system directly.
2. Opens the **target** (internal controller) read-write and replays every event onto it, so the
   whole system sees the external pad as the internal one.
3. Unlinks the external controller's `/dev/input` node, which makes Android drop it from the device
   list. The node is recreated on exit. Extra players (P2–P4) each get a virtual Dock Pad uinput
   device fed from their own `--extra-source`, with their own hide nodes. Each Dock Pad has the
   standard HID gamepad layout, plus Home (`KEY_HOMEPAGE`) and Back for buttons mapped to them,
   `BTN_Z` and `BTN_C` for M1 and M2, and
   its own binding table (`bindings_2` to `bindings_4` in the config), built the same way as Player
   1's: the SDL_GameControllerDB profile, then the user's fixes, resolved against the Dock Pad's
   codes. A pad whose kernel driver uses the other layout (right stick on `ABS_RX`/`ABS_RY`, triggers
   on `ABS_Z`/`ABS_RZ`) lands on the Dock Pad's right stick and triggers, with trigger travel
   rescaled. Map works per slot through the `slot-capture` and `slot-monitor` commands. A pad the
   firmware republished as a twin gets the same profile as the pad itself on the RP6, whose twins
   carry the pad's own codes: the database entry is counted over the real pad and applied to the twin,
   so a pad maps the same either way. On handhelds not measured to do that, a twin is trusted as
   already translated.
4. Writes `pid` and `heartbeat` files the app polls to track liveness.

What belongs to a physical controller (its open device, stick ranges and hidden nodes) is kept in
one struct, [`pad_source.h`](../android/app/src/main/native/pad_source.h), apart from what belongs
to a player (the output pad, mapping and held buttons). The `arrange` command exchanges those
structs between players, so a new player order destroys no Dock Pad and Android sees no disconnect.
Before it moves them, it releases whatever those players hold. `arrange` can also pause Player 1.
The daemon then keeps Controller 1 open but gives it back to Android, so the Retroid's own controls
can take over while Players 2–4 play on.

On a handheld with rear buttons (`rearKeys` in `HANDHELD_PROFILES`), every controller also has the
controls M1 (`BTN_Z`) and M2 (`BTN_C`), the codes the built-in controller reports for them. Dock Pads
declare both. The controller database's `paddle1` and `paddle2` are M1 and M2. The daemon forwards a
key with no binding unchanged, so an external pad's own `BTN_C` or `BTN_Z` already presses M2 or M1.
The app keeps that when the database says nothing about the button, and binds it to an axis the target
does not have, which writes nothing, when the database calls it something the app has no control for
(`guide`, `misc1`, `paddle3`, `paddle4` and the like).

## Running without root

The stock firmware ships a privileged `PServerBinder` service. The app obtains it by reflection and
drives it with a raw binder transaction that executes a shell command as root — no Magisk, no `su`.
Same technique as ClusterTune and PULSE.

These properties of the service shape the implementation:

- It **returns only the first line of stdout and no exit code**, so reads stage their full output
  through a file the app reads back, and status checks use a token in stdout rather than an exit
  code. The app makes that file in its own directory and root only writes into it, so a read is one
  command.
- A command longer than about 250 bytes returns an empty success **without running**, so long ones are written to a script in the app's own directory and run with `sh`.
- A transaction blocks for as long as its command runs, so every command runs under `timeout` and is killed after 20 s.
- Separate PServer processes can run at the same time. Calls that share one transaction path stay serialized.

The daemon runs in the foreground of a launcher script. `PServerShell.launchDaemon` writes that
script and starts it with `sh <script> </dev/null >/dev/null 2>&1 &` — the `&` is on the wrapper
`sh`, not on `input_mirror`. There is no `setsid`. A session leader is SIGHUP'd when the transaction
returns, and so is a directly backgrounded binary. The daemon exits on `SIGHUP`, so either of those
looks like a start that never stuck. The still-running `sh` is what keeps the child alive.

`launchDaemon` keeps the PServer transaction open until this app's own daemon pid is found or a short
wait expires (20×100 ms, up to about 2 s). That closes the race where stop runs in the next
transaction before the daemon process exists.

### The Odin 2 Mini

The Mini publishes `PServerBinder` — the handle resolves and reports itself alive — but every
transaction against it throws `DeadObjectException`, because the process behind the service is gone.
Confirmed on firmware `V1.0.0.117_20240626`.

Nothing in the app can work around a service that isn't running, so availability is decided by
whether the service **answers a real transaction**, not by whether it resolves. Devices that fail
that check are told so rather than left with an app that installs fine and silently does nothing. If
a newer firmware brings the service back, the app should work with no changes.

## Hiding the external controller

Two platform details make this possible:

- An **open file descriptor outlives `unlink()`**, so deleting the node cuts the framework off
  without costing the daemon its input stream.
- Android's `EventHub` **watches `/dev/input` with inotify** and drops a device the moment its entry
  vanishes.

Restoring it is the fiddly half. The node is rebuilt (`mknod` with the mode, uid, gid, and SELinux
label recorded when it was hidden; when a state file left those unset, mode `0660`, owner
`root:input`, and the `u:object_r:input_device:s0` label) in a staging path **outside** `/dev/input`, then
hard-linked into place — so `EventHub` only ever sees a fully-labelled node and never races a
half-built one.

Before unlinking anything the daemon confirms the node's identity via `EVIOCGID`, unless the node is
the grabbed source (`own_rdev`). It also refuses the built-in target's device number. Event numbers
get recycled across reconnects, so a path resolved a moment ago may point at a different device by
the time the daemon acts on it. Immediately before a grab, the daemon confirms `EVIOCGID` against the
vendor, product, and uniq the app named (a uniq only for a node that reports one). What it hid is recorded to a state file, so a crash can be healed rather
than leaving a controller invisible. The supervisor heals orphans on its next tick.

## Changing a setting without restarting

A live option change must not restart the daemon: a restart releases the exclusive `EVIOCGRAB`
before the next session can take it, leaving the pad visible to the whole system for about a
second. Instead:

1. The app serialises the live options to `input_mirror.config.json` in its own directory, writing a
   temp file and `rename()`-ing it into place. Rename within one filesystem is atomic, so the daemon
   can never read a half-written document and neither side needs a lock.
2. The app writes `reload` to a fifo it created itself with `Os.mkfifo`. **This deliberately does not
   go through PServer**, whose transactions are serialized process-wide — the app owns both the
   config and the fifo, so a toggle never queues behind anything.
3. The daemon watches that fifo in the same `poll()` as the source, and swaps its config between two
   events. The forwarding path and the grab are untouched.

The fifo is opened `O_RDWR` by the daemon so it is its own phantom writer: as the only reader it
would otherwise get `POLLHUP` on every gap between writes and spin the loop. The app writes with
`O_NONBLOCK`, so a dead daemon fails immediately instead of blocking the writer forever.

Applying a config is a reconcile, not an assignment: a flag turning **off** may own live state that
only the old value knows how to unwind — dropping the virtual mouse while its pointer exists would
strand a uinput device and a visible cursor. Turning one **on** needs no such care.

The acknowledgement closes the loop. Each change advances a generation the daemon echoes in its
heartbeat, so the app can tell an applied change from one in flight. A config that fails to parse is
never adopted: the running one survives, and the generation the app is waiting for simply never
arrives. The supervisor bounds that wait per generation:

- It pushes the config up to **3 times**, one per tick.
- If the echo still has not come, it **restarts the daemon once**. A fresh daemon also gets the
  options as command-line flags, which it falls back to when the config file is unusable.
- If even that daemon does not echo the generation, it **holds**: no more pushes or restarts, and one
  log line. More restarts would only flash the pad visible on every round.

The switch on screen keeps the value the user chose throughout; the app does not flip it back. If
the fifo cannot be written at all, the supervisor stops the daemon straight away and the next tick
starts a fresh one. A newer change starts the count over.

A new player order, and switching Use Retroid's Controls When Docked while Controllers 2–4 play, go
through the `arrange` command in the same way. The heartbeat's `players` line confirms them: after 2
commands without the wanted answer the daemon is restarted once.

What still restarts the daemon is changing **which devices** are mirrored: another controller for a
player, or a move into or out of an empty one. A pad that joins as Player 2–4 does not.

## App ↔ daemon protocol

The command line, hidden-state file, config file, control fifo, heartbeat and capture file are
specified in [PROTOCOL.md](PROTOCOL.md).

## Stored state and versions

The files whose format can matter across an upgrade or downgrade say which version wrote them, and
their readers keep a file from a newer version as it is, without acting on it. The rest carry no
version: each is a small value that is rebuilt or rewritten in normal use.

| File | Version | Newer than this build |
|---|---|---|
| Settings (`SharedPreferences`, `schema_version`) | 3. Ordered migrations run once, on first touch: v1 moves the old favourite and priority list into the four slots and deletes those keys; v2 moves the launch record out to its own file; v3 turns Automatic Forwarding and the stored TV/handheld override into the one When Docked choice (a stored override wins, otherwise Automatic Forwarding decides) and deletes those keys and the old rumble settings. One setting is not migrated: Select + R1 Home (`select_r1_home`), while never set, follows the switch it had when it closed the app (`combo_hold_kill_app`). | Read but never written. The supervisor stops forwarding, puts back hidden controllers and Bluetooth left off by an interrupted bounce, and starts nothing else (no daemon, no extras); the app shows a dialog whose only action is Reset. |
| Launch record (`input_mirror_runtime` prefs) | None of its own: written by start, stop, adding a Dock Pad, moving controllers between players and Reset, so checking whether the daemon runs writes no settings. | — |
| Hidden-state file | Header line, version 1. | Kept as `.future-<time>`, not healed. |
| Restore plan (`input_mirror.restore`) | Header line, format 1. Rewritten from the baselines whenever they change. | Not replayed. |
| Extras baselines (`system_extras_baselines.json`) | `"version": 1`. | Kept untouched. Nothing is restored from it, no new baselines are saved over it, and dock writes that would need one are skipped. A notification says so. |
| Controller profiles and remaps (`input_mirror` prefs, one record per controller) | Header line `v1`. | Kept as it is. It reads as empty, and changes are not saved over it. Buttons mapped to Home or Back did not raise the version: a build from before them skips those, and drops them at its next save. The same goes for buttons mapped to M1 or M2, and for a rear paddle's own remap. |
| Packs | `"version": 1`. | Rejected and reported (see [PACKS.md](PACKS.md)). |

The extras baselines and the restore plan are written to a temporary file, flushed, renamed into
place, and then their folder is flushed, all before a dock extra changes a setting.

A choice from a list (`system_extra_choices`) is saved by the option's id. One this build does not have
reads as Match Handheld. The fan speed is saved beside it (`system_extra_numbers`), also while another
mode is chosen, and a number outside the option's range is taken as the nearest in it.

Do Not Disturb added an entry to the baselines without raising their version. A development build from
before it reads such a file as damaged and sets it aside. No release is affected.

The TV connect and disconnect delays are kept between 0 and 5000 ms, and a longer one saved by an
earlier build reads as 5000.

Unversioned: the config JSON (rewritten for each session), the Bluetooth allowlist and bounce
counters (`known_bt_pads`), and the `seen_pads`, `pad_layouts`, `pad_names` and `learned_handheld`
preferences.

`pad_names` holds the user's own controller names by stable id. They are only shown: matching, the
daemon and the emulators keep using the name the controller reports. They stay out of the log and the
diagnostics report. Unpairing a controller in Android drops its name as it clears its slot; Reset drops
all of them.

### Backup file

`SettingsBackup` writes one JSON file with a format version, the settings schema, and the `input_mirror`,
`pad_layouts` and `pad_names` preferences. It leaves out the master switch, whether setup was done, the
config generation, and everything about the running daemon, Bluetooth restarts and logs.

Restore Backup lists the backups itself, since Android's file picker cannot be used with a controller.
`BackupFiles` reads `Download/Rp6DockDoctor` as root, past the view of it that shows an app only the files it
made: after a reinstall, or for a file copied from a PC, that would be none. One root command returns every
plain `.json` file of up to 1 MB that names the app, and those that parse as a backup are listed, by the date in
their name. The one chosen is then read again.

A backup can come from anywhere, and some settings decide what runs as root, so the whole file is checked
before anything is written:

- Only known keys of the right type are taken. A wrong type, an unreadable button map or a file over
  1 MB refuses the file. So does a format or schema newer than the build's.
- Auto-Close packages must be ones the Auto-Close tab offers now. Extras, their options and numbers must
  be in the device pack. Others are left out.
- Button maps are decoded and written again, so nothing unread is kept. One in a newer format than the
  build reads is left out when a backup is saved, and a restore then removes it from the device, as it
  replaces every button map.
- A controller in two slots keeps only the first.

It is then written under the daemon lock, one commit per preferences file. If one cannot be written, all
three are put back as they were. An older schema goes through
the migrations, the config generation advances, and the supervisor's next tick acts on the new settings.

## Latency

Forwarding costs one read and one write per event, with the daemon at `nice -20`.

In the app, what the user waits for is privileged reads. Each is a PServer transaction, takes about
0.1 s on the RP6, and waits its turn behind every other caller, so a screen is fast when it asks for
few of them:

- `InputDeviceRepository.inOneRead` answers every question asked inside it from one read of each device
  list. It holds for the calling thread and ends with the block.
- `inKnownRead` does the same from the last read, without a command, for as long as nothing has changed:
  Android's device ids, which are never reused, and whether the mirror runs (`KeptDeviceLists`). The
  supervisor's ticks, the screens and the face buttons use it, so a docked game costs one read of the
  kernel's list every 30 s, which checks that nothing was missed. Setup, Press to Map and the problem
  report read afresh.
- The built-in pad's layout comes from whatever listed the controllers last.
- The mapping screen reads its controller once (`SetupReads`), and its drawing, Test, Press to Map and
  navigation share that. The reading is dropped when the screen closes or switches controller, when the
  controller disconnects, and when a profile is saved or reset.
- A controller can come back in another mode with the same ids and event node, which none of those
  notice. Press to Map therefore shows its steps at once but takes no press until one more read has
  confirmed the controller. If it changed, the screen reads it again and asks the user to start over.
- A disconnect while docked costs the supervisor one extra tick, with one listing of the controllers,
  about 2 seconds later: that is how `PadAnnouncer` tells a disconnect from a blip.

## Controller battery

`PadBatteries` keeps the level of each connected controller, or that it has none to show, and `GattBatteryReader`
reads it from Bluetooth's battery service (`180F`, characteristic `2A19`) as an ordinary app. Only paired
Bluetooth LE or dual-mode controllers connected over Bluetooth are asked, one at a time, on a thread of its own, for at
most 10 seconds each.

- A controller is asked when it connects, every 10 minutes while docked with the app on, and when the Dock or
  Controllers tab opens with a level over a minute old. One that fails is asked once more a minute later,
  then not until it connects again. One that cannot be asked (no permission, Bluetooth off or not
  answering, in use by cable) is checked every minute, which reaches no controller.
- After a time in which the app did not look at the controllers (undocked, off screen), each counts as newly
  connected. A level under 10 minutes old is kept until it is next read.
- It needs the same permission as Bluetooth Reconnect, `BLUETOOTH_CONNECT`. Controllers in no slot are asked too,
  so that the level is there as soon as one is chosen for a player.
- A failed read shows no level rather than an old one, and is logged once for each controller without its address.
  A level that is read is logged with the time it took.
- Android's own ways to ask (`InputDevice.getBatteryState`, and `dumpsys input`, which reads every battery)
  are not used for it. The system holds the lock all input needs while it waits for the controller, and one
  that does not answer stopped all input for 10 to 20 seconds on the RP6.
- PlayStation and older Nintendo controllers report through the kernel instead, which the app does not read.
- A controller with no level, for any of these reasons, shows a battery with a question mark in it, and No Battery Info on the
  Dock tab. Until it has first been asked it shows neither. One that cannot be asked, such as a wired
  controller, shows that at once.
- `LowBatteryWatch` says a player's battery is low once at 15% or less, and again only after it has been above 20%.
  It waits for other messages to have been on screen for 4 seconds, since a new one replaces them.

## Known limitations

- Event node paths (`/dev/input/eventX`) are unstable across reconnects and reboots. Match order
  depends on which pick it is:
  - **Controller slots** (`controllerSlotIds`) are the assignment source of truth. An assigned
    Controller 1 matches stableId only. While that pad is absent, Players 2–4 run on their own
    (`--no-primary`), and the daemon restarts with Player 1 when it arrives. While the Retroid's
    controls play the dock, the daemon holds a connected Controller 1 paused (`--primary-paused`), so
    switching back needs no restart. One that connects during that time is not attached until the
    switch back, which then restarts the daemon once.
  - An empty Controller 1 with any other slot set auto-picks the first eligible pad that is not
    reserved for Controllers 2–4.
  - With any slot set, Controllers 2–4 use only the pads assigned to those slots. A pad that turns
    on while the daemon runs joins through the `add-extra` fifo command, without a restart.
  - With every slot empty, a **manual pick** matches its saved stableId when one was recorded,
    otherwise GUID plus name (GUID alone when no name was saved). With no pick, the first other
    controller is used. Up to three further connected pads become Players 2–4, and are grabbed and
    hidden like assigned ones.
  - A source that is not the live pick is matched by stable id, then by the slot assignment.
  - **Same-name tags.** When two pads on the Controllers screen share a name, each shows a tag
    in parentheses: the end of its Bluetooth address, the end of a USB serial, or `#n`. A pad
    counts while connected (including while forwarded and hidden, read back from `/proc`), and a
    Bluetooth pad in a slot also counts while it is off but still paired. A pad without a
    Bluetooth MAC counts only while connected. Forgetting a pad in Android settings clears its
    slot and the name it was given; nothing is cleared while the paired list cannot be read (no permission, Bluetooth off,
    or an empty list). An address the app has never seen paired is not cleared by the list: some
    USB pads report their Bluetooth address.
- Controller GUIDs still derive from vendor + product only, so two identical controllers share a GUID;
  when both expose a distinct `uniq`, stableId tells them apart. When two listed pads still resolve
  to one stableId (no MAC or port, or a twin that inherited a same-name pad's MAC), the pad that
  carries the MAC keeps it, else the oldest pad does. Each other pad gets
  `<vendor>:<product>/name/<name>/<n>`, numbered from 2 in input order. That id survives a
  reconnect of the same pads, unlike the kernel input number, but two identical pads can swap
  places, and with them the names the user gave them, when they reconnect in the opposite order.
- "Home as Back" injects a framework-level Back key, on the release of a press shorter than 700 ms;
  a longer hold (how many pads power off) sends nothing. Apps reading controllers directly via evdev
  (some emulators) may not react to it.
- While hidden, the external pad is invisible to everything — it stays connected at the transport
  level (still paired in Bluetooth settings, still enumerated over USB) but is no longer an input
  device to anything but the daemon.
- The virtual mouse can't drag the notification shade open the way a finger swipe does, so **R1**
  toggles it via a system command. The app tracks that state itself, so closing the shade another way
  may cost one extra press to resync. The shade moves when R1 is released, and not if Select was held
  at any point of the press, which makes it the Home shortcut.
- The mirror writes directly to the internal controller's evdev node, which depends on the device
  exposing it that way. (The virtual mouse is the exception — it creates its own `uinput` pointer.)
- **Custom mappings do not move the combos or the mouse buttons.** Select+L1, Select+R1, L3+R3, and the
  A/B/R1 controls inside mouse mode all read the pad's *physical* codes, because the mapping is
  applied on the forwarding path and those never reach it. This is deliberate: a combo that moved
  when you remapped your face buttons would be a combo you could accidentally remap away, with no way
  left to get back. Remapping A does change what the game sees; it does not change which button
  left-clicks in mouse mode.
- **A button mapped to Home or Back acts on every press**, so a shortcut that uses it stops being usable
  on Controller 1: Select for both Select shortcuts, R1 for Select + R1, and so on. A mapped Home or Back
  is not sent while that controller's setup screen is open, and Select + R1 does nothing: Android lets no
  app block Home, and it would close the screen.
- **With Select, L1 and R1 all held, neither Back nor Home fires.** Each needs a fresh press afterwards.
- **A config without a `bindings` key clears the mapping** rather than keeping the one in force. Every
  other field in a partial config falls back to the running value; this one does not, because
  "no bindings" has to be expressible — otherwise a cleared mapping could never be pushed to a live
  daemon. The app always writes the key explicitly, empty array included.

## Building from source

**Prerequisites:** JDK 17, Android SDK (compileSdk 37.1), and an NDK only if you intend to change the C
core — a prebuilt binary is committed. The committed daemon was built with **NDK 28.2.13676358
(r28c)** (clang 19.0.1 / `r530567e`). When `ANDROID_NDK_HOME` is unset, `scripts/build-input-mirror.sh`
and `scripts/build-input-mirror.ps1` select the directory named `28.2.13676358` if it is installed,
and only otherwise the newest NDK. They warn when the selected basename differs.

```powershell
# App
.\android\gradlew.bat -p .\android :app:assembleDebug
adb install -r .\android\app\build\outputs\apk\debug\app-debug.apk

# Native binary (when android/app/src/main/native changes). Uses ANDROID_NDK_HOME if set;
# otherwise NDK 28.2.13676358 when that directory exists, else the newest NDK under
# %LOCALAPPDATA%\Android\Sdk\ndk. scripts/build-input-mirror.sh does the same.
.\scripts\build-input-mirror.ps1
```

The daemon is one binary split across a few translation units — `input_mirror.c` holds the mirror
loop and its handlers, `pad_source.c` a physical controller and its hidden nodes, `multi_pad.c` the
P2–P4 virtual Dock Pads, `config.c` the live configuration, `control.c` the control fifo's commands,
`args.c` the command line, `restore_plan.c` the keeper's restore plan, `hide_nodes.c` the
hide/restore/heal of `/dev/input` entries, `mapping.c` the per-controller remapping, `capture.c` the
wizard's capture step and monitor echo, `mouse.c` the virtual pointer (uinput identity
`0x2323:0x0001`), `source_state.c` what the controller itself holds, to catch up when the kernel
drops events (`SYN_DROPPED`), `log_trim.c` the in-place trim that keeps the daemon's log bounded
within one session, and `evdev.c` the few write primitives the rest share. The build script compiles
every `.c` in that directory, so adding a module means dropping a file in rather than editing the
script.

It builds with `-Werror` and the usual hardening for something that runs as root
(`-fstack-protector-strong`, `-D_FORTIFY_SOURCE=2`, PIE, full RELRO, non-executable stack). Because
the artifact is committed, a warning nobody notices in a local build would otherwise ship —
`-Werror` is what makes the build itself the thing that refuses.

`scripts/build-input-mirror.sh` / `.ps1` record the binary's SHA-256 beside it
(`input_mirror.sha256`) and a content-only digest of all `native/*.c` / `*.h`
(`input_mirror.sources.sha256`, sorted per-file hashes with no paths so checkouts agree across OSes).
`scripts/check-input-mirror-sync.sh` / `.ps1` verify the committed binary matches `input_mirror.sha256` and
that the native tree matches `input_mirror.sources.sha256`; a missing hash file fails the check. The tracked `pre-commit` hook (install once with `scripts/install-hooks.sh` or `.ps1`)
runs `spotlessCheck` when it finds a JDK, and refuses a commit that touches `native/*.c` / `*.h` without
staging the rebuilt binary and refreshed hash files; `commit-msg`
checks the message. CI repeats the sync check and also rebuilds the daemon with the Linux NDK
(`scripts/verify-input-mirror-linux-ndk.sh`), failing if it differs from the committed binary; the
release workflow does the same before it builds.

It targets `arm64-v8a` and drops the result into
`android/app/src/main/assets/input_mirror/input_mirror`, which is tracked intentionally so users
don't need an NDK. **Rebuild and commit it in the same commit as any native source change**, or the
repo describes one daemon and ships another.

Stack: Kotlin 2.4.21 · Compose + Material 3 (BOM 2026.12.00) · Gradle 9.9.4 · AGP 9.5.3 (built-in
Kotlin) · JVM toolchain 17 · minSdk 28 · targetSdk 35 · compileSdk 37.1. The Compose BOM and
`core-ktx` require compileSdk 37.1; targetSdk stays at 35 so runtime behaviour does not change with
the toolchain. Versions live in `android/gradle/libs.versions.toml`. SDK levels, the JVM toolchain,
Lint, Detekt and Kover are set once in the convention plugins in `android/build-logic/`
(`rp6.android.application`, `rp6.android.library`, `rp6.jvm.library`).

## Retroid Pocket 6 notes

- Handheld detection uses the hard-coded `HANDHELD_PROFILES` table (vendor `0x2022`, built-in product
  `0x3001` for RP6). The device pack (hooks, permit lists, system extras) is picked separately, by
  matching `Build.MODEL` (`Retroid Pocket 6`) against each pack's `models` list.
- Built-in `/dev/input` node has no `EV_FF`; game rumble still reaches the handheld motor via
  Android’s vibrator path. The control-fifo `rumble …` command is a **stub** today (parsed and
  logged; no `EV_FF` upload yet), so the daemon does not advertise `rumble` and the app has no
  rumble settings.
- Virtual extras are named **Dock Pad 2/3/4** (vendor `0x2323`, products `0x0003`–`0x0005`,
  i.e. `0x0001 + slot`). The virtual mouse is product `0x0001`; its touch helper is `0x0002`.
- On stock firmware, apps cannot call HID `connect()` (`BLUETOOTH_PRIVILEGED`), so docked reconnect
  of allowlisted pads bounces the adapter through PServer (`cmd bluetooth_manager disable/enable`),
  which drops every Bluetooth device briefly. It does so once per drop, after 12 seconds of
  continuous disconnection, and never while a controller or other input device is connected over Bluetooth.
  While an A2DP, headset, hearing aid or LE Audio device is connected, or its state cannot be read, and
  for 12 seconds after it goes, the drop stays pending and no bounce is counted. LE Audio is also looked
  for among the audio system's outputs. On Android 13 a profile that cannot be read mostly reports itself
  disconnected, which the app cannot tell apart.
  With Bluetooth Reconnect off it never does; a bounce already interrupted is still finished.
- Application id: `com.jessemull.rp6dockdoctor`, and `com.jessemull.rp6dockdoctor.debug` for debug
  builds (Kotlin package namespace remains `com.odininputmirror` from the upstream fork). The two
  install side by side. Paths such as the daemon binary and its files come from the running app's
  `filesDir`, and the daemon is matched by that binary's path, so neither app stops or waits on
  the other's daemon.
- Two installed copies with forwarding on would both grab the same external pad, write to the same
  built-in pad and hide the same nodes. Nothing arbitrates between them, so keep only one enabled
  (see [CONTRIBUTING.md](../CONTRIBUTING.md#device-testing)).

### Root / PServer command surface

All privileged work goes through `PServerBinder` (no Magisk/`su`). Typical commands:

- Launch/stop the daemon (`sh` on the launcher script, backgrounded; `pidof`/`kill` for stop and heal).
  The daemon binary itself runs in the foreground of that script. Config JSON and the control fifo
  are written by the app, not through PServer.
- Read `/proc/bus/input/devices` (which node is which controller; the app matches it to the devices
  Android reports itself) via
  `PServerShell.read`, which root writes to a file in the app's `filesDir`. Files an earlier version
  left under `/data/local/tmp` are swept at start.
- Restore Backup lists and reads the files in `/data/media/<user>/Download/Rp6DockDoctor` (`find`, `grep`, `date`,
  `cat`, `head`), plain files only. Nothing is written there as root; see [Backup file](#backup-file).
- The diagnostics report runs `getprop ro.build.display.id` and `getenforce`.
- `dumpsys activity activities`, to see which app is on screen before Auto-Close closes it.
- Debug builds only: `DeviceCheckReceiver` runs any command it is sent through `PServerShell`, for
  `scripts/device-check.sh`. It requires `android.permission.DUMP`, which adb's shell holds and an
  installed app gets only if someone grants it over adb. Release builds do not contain it.
- Pack hooks (`PrivilegedHookShell`): `am force-stop`, `am start` of the launcher activity, `setprop`, `settings put` /
  `settings get` / `settings delete`, `getprop` — only keys allowlisted on the device pack — and
  `cmd notification set_dnd priority` / `off` and `settings get global zen_mode`, fixed in code. The
  Pocket 6 pack allows these:
  - properties: `persist.sys.retroid.gamepad_takeover`, `persist.vendor.debug.mode`;
  - `system` settings: `accelerometer_rotation`, `user_rotation`, `performance_mode`, `fan_mode`,
    `fan_speed`, `min_refresh_rate`, `peak_refresh_rate`, `is_charging_separation`,
    `joystick_light_enabled`, `vibrate_on`.
  Force-stop and launch reach only packages the user turned on in Auto-Close, out of the
  candidates `autoCloseCandidates` offers: user-installed launchable apps (LAUNCHER and HOME
  `<queries>` entries, no `QUERY_ALL_PACKAGES`) with a valid package name. System apps, the home
  screen and this app's own packages are never candidates. A launch follows a close only for the
  chosen app that was on screen, and only on a real dock or undock.
  Undock, or turning the extra off, restores the captured value. An unset property is put back as `""`. An extra
  whose current value cannot be read, after a second try, is not applied. A setting that had no value
  is written with the pack's undock value, and deleted when there is none.
- Hooks follow the dock session (docked and the master on, `DockSessionTracker`), not the pad
  mode, so a dropped pad or a controller switch never runs them. A real dock runs the device dock hooks
  and closes Auto-Close emulators; a real undock closes emulators and runs the device undock hooks.
  Turning on or off while docked, or a restarted process, does neither.
- Extras are brought in line with the settings at the end of every tick, after forwarding has been
  started or stopped, because each write takes a moment. In a session, `HookRunner.syncExtras` applies
  what is new or changed and restores what is no longer wanted. It compares choices, not live values,
  so a change made in Retroid's own settings while docked stays until undock. Outside a session every
  extra still applied is restored. A failed write or restore is retried after a minute, and a failed
  restore is shown on the Extras tab until it works. A Turn Off or Reset during the extras stops them.
  The app log has a line with how long each change took. After an undock, an app closed by Auto-Close is
  opened before the extras go back. On a dock with a controller it is opened once forwarding has
  started, which is after them.
- The firmware sets the fan itself when the performance mode changes. The pack lists such settings as
  `firmwareRewrites`; a second after the change the app writes the fan's chosen mode, or the
  handheld's own, again. For a handheld whose fan was Off that is Smart in the faster modes, as the
  firmware itself chooses, and Off in Standard. Other extras are written during that second. Fan Off is
  written only once Standard has been. Two extras that change one setting share its first original value.
- The firmware also sets the fan to Smart each time the battery starts charging (Retroid's setting that
  turns the fan on while charging, on by default), and forgets the mode before it once anything else
  writes the fan. A powered dock starts charging before the app sees the display. The pack lists this as
  `chargingRewrites`. `ChargingWatch` follows the setting and the battery, so the mode from before
  charging is what undocking puts back. When charging starts again while docked, the next tick writes the
  chosen fan mode again. An app started after charging began takes the mode it finds as the handheld's own.
- Do Not Disturb that was already on when docking is left alone, and stays on after undocking.
- With the Do Not Disturb extra on, a Do Not Disturb schedule that starts while docked ends when you undock,
  until its next start. Android's off command also snoozes every schedule running at that moment.
- Uninstall backstop: while any extra is applied, the app keeps `input_mirror --keeper` running and
  mirrors the baselines into `input_mirror.restore`. If the app's data disappears, the keeper puts
  those values back through `execv` (no shell); see [PROTOCOL.md](PROTOCOL.md). A keeper left by an
  older build is replaced the first time the new one needs it.
- Bluetooth bounce: `cmd bluetooth_manager disable; sleep 2; cmd bluetooth_manager enable`.
- Commands the **daemon** runs as root (fixed strings in `input_mirror.c`, never pack JSON):
  `input keyevent 4` (Home as Back and Select+L1), `input keyevent 3` (Select+R1), and
  `cmd statusbar expand-notifications` / `cmd statusbar collapse` (virtual-mouse shade).

## Testing

Unit tests cover the pure logic. The C sources also have host tests in
`android/app/src/test/native/`. `run.sh` compiles the daemon together with the tests using the host C
compiler (`cc`, or `$CC`), with AddressSanitizer and UndefinedBehaviorSanitizer, and runs them with
no device. They cover the combos, capture, mouse mode, config reload, exit cleanup, `--heal` and the `--keeper` restore plan.
They need Linux or WSL (or Docker) for the `linux/input.h` headers, and root and `/dev/uinput`,
because they create uinput devices and nodes under `/dev/input`. A plain user shell or an
unprivileged container fails; [CONTRIBUTING.md](../CONTRIBUTING.md#build-and-test) has the
`docker run --privileged` command CI uses.

Unit tests, Android Lint, `scripts/check-input-mirror-sync`, the daemon rebuild, the Docker native
daemon tests, and the gitleaks scan run in the release workflow without a device. Run
`android/app/src/test/native/run.sh` (or the Docker gate) locally before shipping native changes.
Paths that only break on real hardware — evdev grabs, node lifetimes, SELinux labels, Bluetooth
reconnect — still need a handheld.
