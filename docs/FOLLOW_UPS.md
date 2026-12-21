# Follow-ups

Work found during the app copy rewrite (`chore/app-copy-rewrite`) that is more than a copy change.
Each item is meant for its own MR unless noted.

## Features

### Rumble on external controllers

Rumble was removed from the app in 0.2.0 (settings, `RumbleBridge`, the test pulse) because nothing
worked end to end. The daemon still parses the protocol's `rumble` command so the protocol is unchanged:

- The daemon's `rumble` command is parsed and logged, then dropped (`apply_rumble_command` in
  `input_mirror.c` has a TODO).
- Nothing picks up a game's rumble. Android sends it to the handheld motor.

Plan:

- **Players 2–4 (medium).** Dock Pads are `uinput` devices the daemon creates (`multi_pad.c`).
  Declare `EV_FF` / `FF_RUMBLE` on them, service the kernel's FF upload and play requests in the
  daemon loop, and replay the effect on the real pad with `EVIOCSFF`. Only pads whose kernel driver
  supports FF will rumble (Xbox, PlayStation, and Switch Pro usually do).
- **Player 1 (research spike).** Player 1 writes into the built-in controller's real node, which has
  no FF. Rumble goes to the handheld motor through Android's vibrator. Needs an on-device spike to
  see whether the vibrator path can be hooked. Making Player 1 virtual would break the "no
  remapping" promise.
- Then add a Rumble section, shown only when it works (the daemon's `rumble` capability alone is
  not enough).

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

The flow is done: a device check first, notifications, one play-with question, controllers, and a
finish step that turns the app on and offers Add to Quick Settings. Still open:

- **Teach button testing.** After assigning controllers, show the "Test buttons" screen once so users
  know where remapping lives (0.3.0, with mapping for all four controllers).
- **Visual redesign** of the wizard layout.

## Checks on device

- Retroid Gamepad Takeover and Run Fan Faster: confirm what each does on hardware (device test M5)
  and record it in COMPATIBILITY before shipping. Remove an extra that does nothing.
- Quick Settings: confirm the steps to add the tile match Retroid's firmware (Help describes them).
- The longest Dock status line ("Connect your controller, then plug in your TV." and "Playing with" plus a long
  controller name) fits on screen.
- The "Choose a controller for each player" hints and "You pressed this controller" fit on the
  Controller row titles.

## Small cleanups

- `RumbleBridge.kt` comment about verifying the EV_FF path is out of date.
- `ForwardedTracker` comment says "a third" while the code uses 0.3.
- `input_mirror.c` rumble comment (changing it means rebuilding the daemon binary).
- Virtual Mouse help and description do not mention right-stick scrolling.
- The pre-commit hook's `spotlessCheck` fails in linked worktrees (JGit cannot find the repo). Run
  `cd android && ./gradlew spotlessCheck` from the main checkout before opening the PR.
