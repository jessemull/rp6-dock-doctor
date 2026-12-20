# Follow-ups

Work found during the app copy rewrite (`chore/app-copy-rewrite`) that is more than a copy change.
Each item is meant for its own MR unless noted.

## Features

### Rumble on external controllers

The Rumble section is hidden in Settings because nothing works end to end:

- The daemon's `rumble` command is parsed and logged, then dropped (`apply_rumble_command` in
  `input_mirror.c` has a TODO).
- Nothing picks up a game's rumble. Android sends it to the handheld motor, and `RumbleBridge` only
  sends a test pulse.

Plan:

- **Players 2–4 (medium).** Dock Pads are `uinput` devices the daemon creates (`multi_pad.c`).
  Declare `EV_FF` / `FF_RUMBLE` on them, service the kernel's FF upload and play requests in the
  daemon loop, and replay the effect on the real pad with `EVIOCSFF`. Only pads whose kernel driver
  supports FF will rumble (Xbox, PlayStation, and Switch Pro usually do).
- **Player 1 (research spike).** Player 1 writes into the built-in controller's real node, which has
  no FF. Rumble goes to the handheld motor through Android's vibrator. Needs an on-device spike to
  see whether the vibrator path can be hooked. Making Player 1 virtual would break the "no
  remapping" promise.
- Then bring back a simpler Rumble section, shown only when it works (the daemon's `rumble`
  capability alone is not enough).
- Decide whether to keep or delete the unused rumble settings (`setRumbleEnabled`,
  `setRumbleStrength`, `testRumble`) until then.

### Button remapping for all four controllers

Fix Button Mapping (Settings) only applies to Controller 1. Controllers 2–4 are passed through
untouched (`multi_pad.c`) and can only be remapped in each emulator. Users see four identical
controller rows and cannot guess why one is special.

Why Controller 1 needs it: its input is replayed into the built-in controller's node, so Android
reads it with the Retroid's key layout instead of the pad's own, and a pad that numbers its buttons
differently comes out wrong. Dock Pads 2–4 are generic virtual devices and likely have the same
problem.

- Apply a per-slot binding table in the Dock Pad forwarding path (`forward_source_batch`), reusing
  `mapping.c`. Config and protocol need one table per slot.
- Move remapping onto each row in the Controllers tab ("Fix buttons"), the same flow for all four.
  Retire the Settings entry.
- Messaging: two places to change buttons. Dock Doctor makes each controller's buttons come out
  right, once per pad. The emulator decides what each button does in a game. The Retroid's
  Xbox/Nintendo layout setting is compensated by the daemon; mention it in Help only.
- Revisit the Built-In Controller picker in the same Settings section; it is the same kind of
  special case.
- Apply the automatic SDL_GameControllerDB profile (`ControllerProfiles`) to Controllers 2–4 too, so
  known pads need no remapping on any slot. Manual remapping stays the fallback.

## Making controllers and mapping intuitive

The goal is one model for all four controllers, hiding internals wherever possible.

- **Test first.** Replace "Fix buttons" with "Test buttons": a controller picture that lights up on
  press, labelled with what the game sees. A "Fix" step appears only if something is wrong.
- **One plain line per slot.** Player 1: "Works in every emulator automatically." Players 2–4: "Set
  up once in each emulator as Player 2" (3, 4). No "built-in" wording.
- **Help page "Buttons are wrong in a game."** A short flowchart: wrong everywhere means test and fix
  in Dock Doctor; wrong in one emulator means change it in that emulator. One line about the
  Retroid's Xbox/Nintendo layout setting being handled automatically.
- The one difference that cannot be hidden: Player 1 needs no emulator setup, Players 2–4 need it
  once. Explain it once in Controllers and Help, never the mechanism.

## Simplifying the model (internals leaking into the UI)

- **Three switches for one question.** Enable RP6 Dock Doctor, Automatic Forwarding and Use Built-In
  Controller While Docked all decide which controller you play with when docked. Collapse into one
  choice if the behavior allows it.
- **Three status pills.** Display, Forwarding and Controllers (with Standby, Scanning). Replace with
  one status line in user terms, for example "Ready, plug in your TV" or "Playing with 8BitDo Pro 2".
- **Built-In Controller picker.** Asks users to identify a hardware node. Make it automatic and move
  the picker under Troubleshooting.
- **Three exits.** Turn Off, Restore Stock and Reset Everything sound alike. Two are probably enough.
- **Tuning knobs in the main flow.** TV Connection Delay and Retroid Gamepad Takeover belong under
  an Advanced heading.
- Add "does this expose an internal concept the user doesn't have?" to the audit alongside the
  dead-feature checks.

### Auto-Close: let users pick any app

The Auto-Close tab only lists six bundled emulator packs, and each must also be in the manifest
`<queries>`. Nobody maintains the list, and users cannot add an emulator.

- List installed apps with a launcher icon (one `<queries>` intent entry, no
  `QUERY_ALL_PACKAGES`). Bundled packs become suggested entries with a nice name and subtitle.
- Change the force-stop safety rule from "known packs only" to "apps the user turned on". Needs a
  security review.
- Stopgap if this waits: add more common emulator packs and their `<queries>` entries.
- `docs/PACKS.md` "Adding an emulator" leaves out the manifest `<queries>` step.

### Auto-Close: optional relaunch

Packs only `forceStop`. The pack system already supports `launch`, so packs could relaunch the
emulator after closing it. If added, the tab could go back to being called Auto-Restart.

### Setup wizard

The wizard copy was rewritten in this branch; the layout and flow still need work (and a visual
redesign).

- **Teach button testing.** After assigning controllers, show the "Test buttons" screen once so users
  know where remapping lives.
- **Finish step.** End on "You're set": dock to play, Controller 1 works in every emulator, set up
  Controllers 2–4 once per emulator, where to go if buttons are wrong. Offer "Add to Quick
  Settings" here.
- **Fewer questions.** If the forwarding switches collapse into one choice, the Automatic Forwarding
  step becomes "When you dock, play with: your controller (recommended) / the Retroid's buttons."
- **Check the device first.** If the firmware's PServer service is missing, say so on the first
  screen instead of letting the user finish setup on a device where nothing works.

## Behavior fixes

### Daemon restores dock extras on uninstall (release blocker)

Uninstalling while docked with extras on leaves them applied: the saved originals live in the app's
data, which the uninstall deletes. `persist.sys.retroid.gamepad_takeover` and
`persist.vendor.fan.mode` survive reboots and cannot be written from `adb shell`, so the user has no
way back. Today `docs/RECOVERY.md` asks users to run Restore Stock first. Android gives apps no
uninstall callback, so the app cannot do this itself.

- The daemon already outlives the app and exits within a few seconds when its heartbeat file
  disappears. Make that exit the last cleanup.
- Keep a copy of the extras baselines where the uninstall does not delete them (a root-owned file the
  daemon can read), written whenever an extra is applied and cleared when it is restored.
- On the heartbeat-gone exit, the daemon writes each baseline back, then deletes the copy.
- Reinstall: if the copy is still there (for example the daemon was killed before it ran), the app
  restores from it on first start.
- Then drop the manual step from `docs/RECOVERY.md`, `RELEASING.md` and any in-app copy.

### Quick Settings tile and notification buttons while undocked

Undocked, a tile tap silently saves "use the external controller" for the next dock, and the tile
does not change, so it looks like nothing happened. A second tap saves the same choice again. The
notification's controller buttons do the same.

- Make the tile unavailable while undocked, with a "Not docked" subtitle. Do the same for the
  notification buttons (hide them or make them no-ops while undocked).
- Add an "Add to Quick Settings" button (Android 13 `StatusBarManager.requestAddTileService`) on
  the Dock tab or in setup, so users can find the tile.

### Controller choice override

- The manual choice (Dock switch, notification, tile) sticks until Reset and overrides Automatic
  Forwarding. After one tap, turning Automatic Forwarding off stops having any effect.
- Choosing the built-in controller while docked does not disable the external pad.
- The Bluetooth reconnect still runs while the built-in controller is chosen.

### TV Connection Delay placement

The two delays on the Auto-Close tab apply to every dock and undock, not only to closing
emulators. Move the section to the Dock tab or Settings.

## Checks on device

- Retroid Gamepad Takeover: confirm what `persist.sys.retroid.gamepad_takeover` does (device test
  M5) before shipping.
- Quick Settings: confirm the steps to add the tile match Retroid's firmware (Help describes them).
- Long Controllers status pill labels ("No Built-In Controller Detected", "No External Controller
  Detected") fit on screen.
- The "Choose a controller for each player" hints and "You pressed this controller" fit on the
  Controller row titles.

## Small cleanups

- Setup wizard "Checking…" pill uses the `Off` tone; it should probably be `Busy`.
- `RumbleBridge.kt` comment about verifying the EV_FF path is out of date.
- `ForwardedTracker` comment says "a third" while the code uses 0.3.
- `input_mirror.c` rumble comment (changing it means rebuilding the daemon binary).
- Virtual Mouse help and description do not mention right-stick scrolling.
- The pre-commit hook's `spotlessCheck` fails in linked worktrees (JGit cannot find the repo). Run
  `cd android && ./gradlew spotlessCheck` from the main checkout before opening the PR.
