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
- **Repeated Bluetooth restarts.** Switching off the only connected controller while docked can restart Bluetooth up to three times. Restart once per drop, and only after the controller has been gone for 10 to 15 seconds.
- **Bluetooth restarts during play.** With Controller 1 empty, a controller the app picked by itself can be cut off when an assigned one drops. Never restart Bluetooth while a controller in use is connected.
- **Bluetooth left off.** The app stops checking once Android accepts the request to turn Bluetooth back on. Keep checking until it is on.
- **Reports from unsupported devices.** The unsupported device message covers Settings, so no report can be sent. Add Share Report and Save Report to it.
- **Clock changes.** If the system clock jumps by more than a few seconds, forwarding can stop briefly. Check the daemon against a clock that never jumps.
- **Settings read during a change.** A gesture setting changed at the exact moment the app reads its settings can be missed by the daemon. Read the change number first.
- **Resuming Press to Map.** Pressing Next before a returning controller is forwarded again loses every button mapped so far. Keep them and let the user try again.
- **Switching controllers during setup.** Choosing another controller while the first is still loading does nothing. Switch to the one chosen.
- **Failed reset message.** When Reset Settings fails in the newer version message, the reason appears behind it. Show it inside.
- **Extras problems in the app.** Failed restores and rejected device packs appear only as notifications. Show them in the app too.
- **When Extras apply.** The Extras tab does not say that a change waits for the next dock. Say so.
- **Dock Pad help.** Help says Use Retroid's Controls When Docked must be off for Controllers 2–4. They work either way.
- **More screen reader support.** Give the controller number on Map, Move Up and Move Down, announce disabled menus as disabled, and read out status and error changes.
- **Extras after a quick Off and On.** Turning the app off and straight back on while docked can leave Extras unapplied until the next dock.
- **Built-in controller check.** If Android does not list the Retroid's own controller, stop with an error instead of treating an external one as built-in.
- **Settings that cannot be read.** When a setting cannot be read before docking, try again, then skip that extra instead of restoring a preset value later.
- **Bluetooth settings message.** Show a message when Android's Bluetooth settings cannot be opened.
- **Failed Bluetooth restarts.** Tell the user when a Bluetooth restart does not finish. Today it is only logged.

### Tests and upkeep

- **More automated tests.** Cover the supervisor service, Turn Off and Reset, Auto-Close's protection of system apps, and the release scripts.
- **Shared mapping tests.** The mapping rules exist in both the daemon and the app. Run the same test cases against both so they always match.
- **Release crash reports.** Keep the R8 mapping file from each release build, so crash traces can be read.
- **D-pad accuracy test.** The device test accepts any button as a correct D-pad press. Check for the expected direction.
- **Outdated docs.** Correct the list of untranslated text in TECHNICAL.md, and the rotation steps in RECOVERY.md, which always turn auto-rotate on.
- **License check.** The app is GPL-2.0 and includes Apache-2.0 libraries. Confirm the two can be combined, with the upstream authors if needed.
- **Higher coverage floors.** Raise the minimums to near the current coverage, starting with the app module.
