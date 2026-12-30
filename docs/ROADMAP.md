# Roadmap

Planned work for RP6 Dock Doctor. Nothing here has a release date.

## Planned

- **Rumble on external controllers.** Game rumble currently stays on the Retroid. Controllers 2–4 come first; Controller 1 needs research.
- **Bluetooth reconnect switch.** Turn off the Bluetooth restart that reconnects a dropped controller, so headphones and speakers are not interrupted.
- **Stricter code checks.** Split the largest functions and lower the Detekt limits to standard values.
- **One release check.** A single command that builds, installs, docks, plays and undocks in a few minutes.
- **Fixed test IDs.** Give each on-screen control an ID so device tests survive wording and layout changes.
- **Independent device tests.** Each long suite resets permissions and settings before it starts.
- **Tests with new features.** Each feature gets a unit test, plus a device check if it touches docking or controllers.
- **M1 and M2 from an external controller.** Let buttons or a combination on your controller press the Retroid's two rear buttons.
- **Per-game button mappings.** Give one game its own button layout without changing it in other apps.
- **Button shortcuts on every controller.** Let Controllers 2–4 use the gestures too, not only Controller 1.
- **New app icon.** Redraw the Android icon to match the app's current look.

### Fixes

- **Stuck buttons after a stall.** If the daemon stalls and Linux drops input events, a button can stay held until it is pressed again. Read the controller's state again when that happens.
- **Remapped triggers.** On a controller that reports each trigger as both an axis and a button, a remapped trigger may also send its original L2 or R2.
- **Built-in controller check.** If Android does not list the Retroid's own controller, stop with an error instead of treating an external one as built-in.

### Tests and upkeep

- **More automated tests.** Cover the supervisor service, Turn Off and Reset, Auto-Close's protection of system apps, and the release scripts.
- **Shared mapping tests.** The mapping rules exist in both the daemon and the app. Run the same test cases against both so they always match.
- **License check.** The app is GPL-2.0 and includes Apache-2.0 libraries. Confirm the two can be combined, with the upstream authors if needed.
- **Higher coverage floors.** Raise the minimums to near the current coverage, starting with the app module.
