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

## Simplifying the model (internals leaking into the UI)

- Add "does this expose an internal concept the user doesn't have?" to the audit alongside the
  dead-feature checks.

### Setup wizard

The flow is done: a device check first, notifications, one play-with question, controllers, and a
finish step that turns the app on and offers Add to Quick Settings. Still open:

- **Visual redesign** of the wizard layout.

## Checks on device

Before 0.2.0 ships, run the manual list in [DEVICE_TESTING.md](DEVICE_TESTING.md) on hardware,
including M5 (fan and takeover extras) and M17–M24, and record the results in
[COMPATIBILITY.md](COMPATIBILITY.md).

Before 0.3.0 ships, also run M2b (Players 2–4 without Controller 1), M2c (Test Buttons on Player 2)
and M2d (an Xbox-style pad as Player 2).

## Small cleanups

- The pre-commit hook's `spotlessCheck` fails in linked worktrees (JGit cannot find the repo). Run
  `cd android && ./gradlew spotlessCheck` from the main checkout before opening the PR.
