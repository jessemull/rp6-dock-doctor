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
- **Remove Turn Off Handheld Screen Sooner.** It has no useful effect on an official dock, where the Retroid controls its own screen.
- **Per-game button mappings.** Give one game its own button layout without changing it in other apps.
- **Button shortcuts on every controller.** Let Controllers 2–4 use the gestures too, not only Controller 1.
- **New app icon.** Redraw the Android icon to match the app's current look.

### Fixes

- **Stuck buttons after a stall.** If the daemon stalls and Linux drops input events, a button can stay held until it is pressed again. Read the controller's state again when that happens.
- **Remapped triggers.** On a controller that reports each trigger as both an axis and a button, a remapped trigger may also send its original L2 or R2.
- **Extras after a quick Off and On.** Turning the app off and straight back on while docked can leave Extras unapplied until the next dock.
- **Built-in controller check.** If Android does not list the Retroid's own controller, stop with an error instead of treating an external one as built-in.
- **Settings that cannot be read.** When a setting cannot be read before docking, try again, then skip that extra instead of restoring a preset value later.
- **Saved settings after power loss.** Make sure the values that Extras restore survive a sudden loss of power.
- **Leaving the Test screen.** Holding Select + Start should end the test even when either button is remapped.
- **Bluetooth settings message.** Show a message when Android's Bluetooth settings cannot be opened.
- **Failed Bluetooth restarts.** Tell the user when a Bluetooth restart does not finish. Today it is only logged.
- **Dock delay limits.** Set a maximum for the dock and undock delays.
- **Screen reader labels.** Announce the selected option in menus, describe the controls on the controller drawing, and name the app on each Add button.
- **Stronger address masking.** Mask Bluetooth addresses in diagnostic reports with a key unique to each install.

### Tests and upkeep

- **More automated tests.** Cover the supervisor service, Turn Off and Reset, Auto-Close's protection of system apps, and the release scripts.
- **Shared mapping tests.** The mapping rules exist in both the daemon and the app. Run the same test cases against both so they always match.
- **Higher coverage floors.** Raise the minimums to near the current coverage, starting with the app module.
- **Old branches.** Delete remote branches that are no longer needed.
