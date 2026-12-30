# Changelog

Notable changes to RP6 Dock Doctor. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/). Release candidates (`vX.Y.Z-rcN`) are published as GitHub pre-releases and use the notes of the version they lead to.

Versions before 0.2.0 were released by upstream [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer).

## [Unreleased]

## [0.2.0] - Unreleased

First release of the RP6 Dock Doctor fork.

### Added

- Button shortcuts on Controller 1: hold Select + L1 for one second to go back, and Select + R1 for three seconds to close the app. Both are on by default. Virtual Mouse is L3 + R3, held for one second. Holding all three of Select, L1 and R1 neither goes back nor closes the app. Since the release candidates, Exit has moved from Select + Start to Select + R1 and is now on unless you turned it off, and Virtual Mouse has moved from Select + R3 to L3 + R3.
- Auto-Close can close any app you installed. Add App lists installed apps; system apps, the home screen and RP6 Dock Doctor itself are never listed, so they are never closed.
- Players 2–4 play without Controller 1. When it is off, the Dock Pads still appear, and the Dock tab says so; when it turns on, it joins as Player 1.
- A controller turned on for Players 2–4 while you play joins without interrupting the others.
- Auto-Close opens again only the chosen app that was on screen when it was closed, on a real dock or undock.
- A Map button on each controller in the Controllers tab, for all four players. The mapping screen shows what the game sees for each press, and a wrong control can be changed there.
- Controllers 2–4 get the same automatic SDL_GameControllerDB profile as Controller 1, and their own button fixes.
- Automatic swap to Bluetooth or USB pads when an external display connects, and back to the built-in pad when it disconnects.
- One Dock setting, Use Retroid's Controls When Docked. The notification and a Quick Settings tile switch the controller for the current dock only, and the switch ends when you undock. The tile is unavailable while undocked or with the app off.
- Players 1–4: Player 1 is forwarded to the built-in pad, and Players 2–4 appear as stable virtual pads.
- Controllers tab and setup wizard for assigning pads to slots, with same-name pads kept distinct.
- Setup checks the device first and stops with the Unsupported Device, Access Denied or Service Not Responding explanation when PServer will not work. Then Options asks about the status notification and what you play with when docked, and offers Add to Quick Settings (Android 13 and later). Gestures comes next. Controllers comes last, and its Done turns RP6 Dock Doctor on. The Dock tab has the same Add button.
- Optional Retroid system extras, captured on dock and restored on undock.
- Device data packs in JSON.
- Turning the app off undoes every system change: it stops forwarding, brings back hidden controllers, writes back dock extras and finishes an interrupted Bluetooth bounce, without closing any app. A report of each step appears if one fails. Reset Everything turns off the same way first.
- Reset & Uninstall help, and [docs/RECOVERY.md](docs/RECOVERY.md).
- Recovery from interruptions: system extras left applied are restored on the next start, a stuck privileged command times out, Bluetooth comes back on after an interrupted bounce, and the supervisor restarts after an app update.
- App–daemon handshake: the heartbeat reports the daemon's protocol version and capabilities. An old daemon is relaunched once, and a daemon that still does not match stops forwarding with a notification instead of misbehaving.
- Settings carry a schema version. Settings from a newer version of the app are never overwritten: forwarding and extras stay off, and the app offers Reset.
- JSON Schemas for packs in `docs/schemas/`, checked in CI.
- Version headers on the hidden-state and extras baselines files.
- Settings → Licenses shows the notices and licence texts of what the app is built from.
- A README section, "How this differs from upstream", compared with Docking Enhancer v0.1.4.
- [docs/SHIZUKU.md](docs/SHIZUKU.md): research notes, with no code, on what a Shizuku or adb-shell backend could do without PServer.
- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) lists checked firmware builds, and [docs/RELEASING.md](docs/RELEASING.md) lists firmware canaries to watch before a release.
- The first screen tells a firmware that refuses the privileged service apart from one without it (a custom ROM) and from one where it does not answer, with advice for each.
- The diagnostics report adds the hidden-node file, the extras baselines, the heartbeat's age and generation, the Bluetooth bounce counters, the hook event log, the firmware build (`ro.build.display.id`), the SELinux mode, and the privileged service's status. Bluetooth addresses stay masked.
- The app log records Bluetooth connections and pairing, when RP6 Dock Doctor is turned on or off, button presses in the app, and how each controller's buttons are read there. Bluetooth addresses stay masked.

### Changed

- The TV connect and disconnect delays can be at most 5 seconds (5000 ms). A longer saved delay now counts as 5 seconds.
- Dock Pads 2–4 now use the standard gamepad layout. A pad that reports its right stick and triggers the other way (many Xbox-style pads on Linux) now lands on the Dock Pad's right stick and triggers, with full trigger travel. If you set up Players 2–4 in an emulator before, check the right stick and triggers there once.
- Button mapping moved from Settings to Map on each controller. Settings no longer has a Controls section.
- The app is restyled: settings in grouped panels with divided rows, one compact button style, a slimmer left rail, smaller headings, and a muted slate blue used only for focus, toggles and the main button. Help, Controllers and setup use the same layout, and each controller's Map button sits beside its select.
- The app no longer asks for notification permission at every start, so notifications you turned off in Android stay off. Turn On in setup or Settings opens Android's notification settings for the app, because a controller cannot work Android's permission prompt.
- New application id, `com.jessemull.rp6dockdoctor`, so the app installs beside upstream Docking Enhancer.
- Version codes come from the release tag and only increase.
- The daemon refuses unknown command-line flags instead of ignoring them.
- The device pack is chosen by the handheld's model name instead of always using the RP6 pack. The unused `vendorId` and `builtInProductId` fields and the `mirror.start` hook action are gone.
- Every pack must declare `"version": 1`. A pack that does not, or that has a malformed entry, is rejected whole and reported in a notification, not partly loaded.
- Checking whether the daemon is running no longer writes settings. The launch record lives in its own file.
- Rumble is removed from the app (its settings, the test pulse and `RumbleBridge`) until it works end to end. The daemon still parses the protocol's `rumble` command, so the protocol is unchanged.
- The RP6 device pack only permits the system properties its extras actually write.
- Failures on screen are worded for the user. Exception text goes to the app log only.
- The supervisor's decisions are a state machine in `:domain` with unit tests, run on one coroutine scope instead of threads and a `Handler`. Its behaviour is unchanged.
- Build toolchain: Gradle 9.9.4, AGP 9.5.3 with built-in Kotlin, Kotlin 2.4.21 (the newest CodeQL can analyze), Compose BOM 2026.12.00, compileSdk 37.1 (targetSdk stays 35). Shared build settings live in convention plugins under `android/build-logic/`.
- The app ↔ daemon protocol specification moved from `docs/TECHNICAL.md` to [docs/PROTOCOL.md](docs/PROTOCOL.md).
- Debug builds install as `com.jessemull.rp6dockdoctor.debug` ("RP6 Dock Doctor Debug"), beside a release. `scripts/device-check.sh` checks that id by default.
- The supervisor is started by the activity, the boot and update broadcasts, and the Quick Settings tile, no longer from the application's start, where a background start was refused.
- Backups and device-to-device transfers exclude all of the app's data.
- UI code: one file per pane, colours from Material theme tokens, gamepad plumbing through a `CompositionLocal` instead of the activity, view-model factories built with `viewModelFactory` and injected dispatchers, and `@Preview`s plus Roborazzi screenshot tests of the main panes.
- On-screen and notification text moved to string resources. Settings toggles announce as switches with their state, rail tabs as tabs, and the controller menu arrow has a label.
- Shared test fakes moved to `testFixtures` in `:domain` and `:data`.
- The Dock tab opens with the overall status in plain words, such as "Ready to Dock" or "Playing With Your Controller", above one row each for Display, Forwarding and Controller.
- Settings is grouped as Notifications, Advanced and Troubleshooting. Advanced holds the TV connect and disconnect delays (they apply to every dock) and Retroid Gamepad Takeover. Troubleshooting holds the Built-In Controller select, logs and Reset. Clear Logs asks before deleting the log.
- Packs can name a `requiresPresentProp` for an extra. On firmware where that property is unset, the extra is hidden and never applied. Run Fan Faster requires `persist.vendor.fan.mode`, which `RP6_V1.0.0.406_20260616` does not have.
- Packs can mark an extra `"advanced": true` to list it under Settings → Advanced instead of the Extras tab.
- Screenshot tests capture whole panes instead of cropping them.
- Profiles from the old button-mapping editor are no longer converted. No published release had that editor.
- The shared diagnostics report no longer lists the apps you chose in Auto-Close, and masks serial numbers that contain spaces.
- Reset to default on a controller's screen resets only that controller, not every one of the same model.
- The themed (monochrome) launcher icon is redrawn as a simple glyph.

### Removed

- Turn Off Handheld Screen Sooner, which had no useful effect on an official dock. If it was applied when you updated, your screen timeout comes back at the next undock, or right away if you are not docked.

### Fixed

- The values that dock extras restore are flushed to disk before anything is changed, so a sudden loss of power is less likely to lose them.
- A screen reader names the app on each Add and Undo button, names each control on the controller drawing, says what a changed button does (a changed stick is read as changed), and says which button choice is selected.
- Holding Select + Start ends a test even when Select or Start is remapped.
- Bluetooth addresses and serial numbers in logs and reports are hashed with a key unique to each install, so a shared report cannot be matched against guessed addresses. An address that stands for a controller with no ID of its own is masked in the app log too.
- A button, D-pad or trigger mapped to a stick now works together with that stick. Before, any movement of the stick replaced it.
- A button shared by two controls stays pressed until you let go of both.
- The Dock tab lists every connected controller with its player number, and stays green when only Controller 2, 3 or 4 is on. It showed "None" before.
- Automatic Forwarding, Use Built-In Controller While Docked and the stored TV/handheld override are replaced by the one Dock setting. Settings migrate once (schema 3): a stored override decides the choice, otherwise Automatic Forwarding does, and the old keys and rumble settings are deleted. A stale override can no longer keep forwarding on after Automatic Forwarding is turned off.
- The Bluetooth reconnect bounce runs only while playing with your controller, never with the Retroid's buttons.
- A controller that drops restarts Bluetooth once, after 12 seconds, instead of again and again, and never while another controller is being played. Bluetooth is turned back on even if the first try does not take, and the Controllers tab says when a restart failed.
- The Unsupported Device notice has Share Report and Save Report, and a failed reset from the "settings too new" notice shows its error there.
- The Extras tab shows problems with extras, such as one that could not be restored. An extra whose current value cannot be read is skipped, since it could not be put back.
- Extras apply again after the app is turned off and on quickly while docked.
- Changing the clock no longer makes forwarding look stopped or running when it is not.
- Press to Map keeps what you mapped when forwarding stops partway, and opening another controller while one loads switches to it.
- A screen reader names the player on the Map and move buttons, and announces Dock status changes, errors and reset progress.
- The Built-In Controller select in Settings works without turning anything else off first.
- Dock extras and Auto-Close follow the real dock and undock instead of the controller mode. A pad dropping, switching to the built-in controller, or turning the app on or off while docked no longer closes emulators or posts a dock notice, and docking with no controller connected applies dock extras.
- Uninstalling (or Clear storage) while docked no longer leaves dock extras such as Run Fan Faster applied. While any extra is applied, a small keeper (`input_mirror --keeper`, no devices held) watches for the app's data to disappear and writes the saved values back. You no longer need to turn the app off before uninstalling.
- Long privileged commands no longer fail silently. The root service ignores commands over about 250 bytes, so those now run from a script.
- Pack problems are no longer dropped silently: a hook with no type or a bad list entry used to vanish from its pack without a word.
- The old favourite and priority-list settings are no longer written alongside the slots, so they cannot drift from them.
- With two copies of the app installed, one no longer deletes the other's privileged read files or ends its daemon-start wait early, and the close-app hold skips both.
- Reset no longer starts forwarding straight away on a docked handheld. RP6 Dock Doctor stays off after a reset until you turn it on. Finishing setup afterwards turns it back on.
- The app log no longer fills with a rumble line on every supervisor tick, which pushed useful history out of shared reports.
- Dock notices, pack problems and the "stuck" warning no longer replace each other in the notification shade.
- Errors on the controller setup screens are translatable strings instead of hardcoded English.
- Messages from the main screen (for example a failed switch or save) now appear as a snackbar. They were set but never shown. Settings results use the same snackbar instead of a toast, and each message shows once.
- Map is enabled for any assigned controller that is connected, docked or not. Some controllers can only be set up docked, and the app says so.
- Help has a "Dock Pad 2, 3 or 4 Doesn't Show Up" entry.
- Virtual Mouse copy names the buttons to hold, and Help says how long, which the daemon requires, and that the right stick scrolls.
- The close-app shortcut never closes your default home app, so a front end such as ES-DE set as home is left running.
- A Dock Pad comes back after its controller reconnects.
- Remapping one direction no longer stops the other half of the same D-pad axis, or moves a right stick onto the triggers. Face buttons chosen for a stick direction keep their names, and Press to Map refuses the D-pad for a stick.
- A button or stick held while mapping starts or a mapping changes is released instead of sticking.
- Testing a controller no longer mistakes a quick first push of a stick for its rest position.
- While docked, the controller no longer moves or presses the screen behind an open menu on the button screen, and the menu no longer gets a second, remapped copy of each press.
- The left stick moves around the button screen while docked, as it does everywhere else.
- Letting go of Select + Start after a test no longer opens a button's menu.
- Moving through the preset menu no longer previews each preset on the drawing; it changes when you choose one.
- The button screen names two pads of the same model apart, in its title, and the pad can be switched by touch during a test.
- A controller that Android reads directly, as with Use Retroid's Controls When Docked, works the app's screens by its saved button layout. With the bottom and right buttons swapped, the button that had just selected went Back, and setup returned to its first page.
- Use Retroid's Controls When Docked now changes only who is Player 1. Players 2–4 keep playing on their Dock Pads; before, turning it on stopped all forwarding and removed them.
- The connect and disconnect delays now apply to what the app does, not only to when it checks.
- Dock extras are restored reliably, and a change that could not be delivered is reported instead of shown as done.
- A Bluetooth bounce counts as finished only when the adapter was turned back on.
- Controller setup, testing and mapping close and reopen cleanly, and touches no longer pass through to the screen behind them.
- The Controllers tab keeps up with what happens to your pads: forgetting a controller in Android clears its slot, and an old "Pressed" badge no longer replays.
- The Quick Settings tile stays current, and a held direction stops repeating when a dialog opens.
- Messages also show during setup, and Turn Off asked for during another action runs when that one ends.
- Number fields keep what you typed, and help and number rows work correctly with a controller and a screen reader.
- A controller with no saved profile that reports its right stick the Linux way no longer has its triggers move the right stick.
- Running Press to Map again on a pad whose face buttons send unusual codes no longer swaps A and B, and Test lights what the game receives.
- Press to Map refuses a press that does nothing on the controller, such as an unassigned paddle, instead of showing it as set and dropping it on save.
- Auto-Close reopening an app no longer turns auto-rotate on or undoes Lock to Landscape.
- Auto-Close opens an app again only after forwarding has started or stopped, so it starts with the right controllers. Docked with no controller yet, it waits up to 10 seconds.
- Settings from a newer version of the app no longer stop left-over dock extras being put back.
- Opening the app right after Clear storage no longer stops the keeper putting the dock extras back.
- On Android 9 and 10 the app can match its own daemon again when stopping it.
- A USB controller that was never paired over Bluetooth keeps its slot when unplugged, even if it reports a Bluetooth address.
- Choosing Keep It Off no longer removes an Auto-Close app carried over from an earlier build.
- An app installed while RP6 Dock Doctor was in the background is listed in Add App when you come back.
- Share Report no longer shows an earlier boot's Bluetooth bounce count.
- A failed start with only Players 2–4 connected is shown as a problem on the Dock tab, not as waiting for your controller.
- The Built-In Controller select leaves out only the controllers being forwarded, so docked it no longer offers the pads of Players 2–4, and undocked it offers every pad.
- Help's If the App Won't Open page says to clear storage or uninstall before restarting, matching docs/RECOVERY.md.
- Help's setup steps name the button that turns the notification on, instead of waiting for a prompt that does not come.
- A Turn Off report names the extras it could not restore as the screen does, and points to RECOVERY.md for the manual steps.
- Stalled and pack-problem notifications can be expanded to read in full, and tapping one opens the app.
- TalkBack says which controller option is selected, that a select opens a list, and whether a pad is connected.
- Press to Map on a controller that already has a profile now does what it asks: the button you press for X becomes X. Before, it was saved the other way round, which showed when more than two buttons were wrong. If an earlier run left buttons wrong, map them again or Reset that controller.
- README now says that Bluetooth can be restarted when a Bluetooth pad drops even though a wired or other non-Bluetooth pad is still connected. The behaviour is unchanged.
- The Dock tab and the Quick Settings tile now report a problem whenever the notification does, in the notification's words, instead of showing the last good state.
- A controller switch made for one dock now lasts until undock or turn off, even if Android restarts or updates the app in between.
- A notification now says when your settings could not be restored after undocking, and how to try again.
- When the app gives up on a system service that has not answered for half an hour, it now leaves a notification saying so, instead of disappearing.
- When the controller being mapped is turned off or goes to sleep, the mapping screen says it is disconnected and greys out Test and Press to Map until it returns.
- Setup now puts the controller's focus on Get Started, Next or Done on every page, instead of sometimes leaving it on Back, Skip or Cancel.
