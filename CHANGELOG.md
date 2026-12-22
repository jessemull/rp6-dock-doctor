# Changelog

Notable changes to RP6 Dock Doctor. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/). Release candidates (`vX.Y.Z-rcN`) are published as GitHub pre-releases and use the notes of the version they lead to.

Versions before 0.2.0 were released by upstream [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer).

## [Unreleased]

## [0.2.0] - Unreleased

First release of the RP6 Dock Doctor fork.

### Added

- Auto-Close can close any app you installed, not only the bundled emulators. Known emulators are listed first; other apps with a launcher icon are listed under Other Apps. System apps, the home screen and RP6 Dock Doctor itself are never listed, so they are never closed.
- Players 2–4 play without Controller 1. When it is off, the Dock Pads still appear, and the Dock Status line says so; when it turns on, it joins as Player 1.
- A controller turned on for Players 2–4 while you play joins without interrupting the others.
- Reopen After Closing, per app: Auto-Close opens the app again right after closing it on a real dock or undock.
- A Test button on each controller in the Controllers tab, for all four players. It shows what the game sees for each press, and Fix changes a button that comes out wrong.
- Controllers 2–4 get the same automatic SDL_GameControllerDB profile as Controller 1, and their own button fixes.
- Automatic swap to Bluetooth or USB pads when an external display connects, and back to the built-in pad when it disconnects.
- One Dock setting, When Docked, Play With: My Controller or Retroid's Buttons. The notification and a Quick Settings tile switch the controller for the current dock only, and the switch ends when you undock. The tile is unavailable while undocked or with the app off.
- Players 1–4: Player 1 is forwarded to the built-in pad, and Players 2–4 appear as stable virtual pads.
- Controllers tab and setup wizard for assigning pads to slots, with same-name pads kept distinct.
- Setup checks the device first and stops with the Unsupported Device, Access Denied or Service Not Responding explanation when PServer will not work. Then Options asks about the status notification and what you play with when docked, and offers Add to Quick Settings (Android 13 and later). Controllers comes last, and its Done turns RP6 Dock Doctor on. The Dock tab has the same Add button.
- Allowlisted emulator restart hooks and optional Retroid system extras, captured on dock and restored on undock.
- Device and emulator data packs in JSON.
- Turning the app off undoes every system change: it stops forwarding, brings back hidden controllers, writes back dock extras and finishes an interrupted Bluetooth bounce, without closing any app. A report of each step appears if one fails. Reset Everything turns off the same way first.
- Undo Changes and Uninstall help, and [docs/RECOVERY.md](docs/RECOVERY.md).
- Recovery from interruptions: system extras left applied are restored on the next start, a stuck privileged command times out, Bluetooth comes back on after an interrupted bounce, and the supervisor restarts after an app update.
- App–daemon handshake: the heartbeat reports the daemon's protocol version and capabilities. An old daemon is relaunched once, and a daemon that still does not match stops forwarding with a notification instead of misbehaving.
- Settings carry a schema version. Settings from a newer version of the app are never overwritten: forwarding and extras stay off, and the app offers Reset.
- JSON Schemas for packs in `docs/schemas/`, checked in CI.
- Version headers on the hidden-state and extras baselines files.
- A README section, "How this differs from upstream", compared with Docking Enhancer v0.1.4.
- [docs/SHIZUKU.md](docs/SHIZUKU.md): research notes, with no code, on what a Shizuku or adb-shell backend could do without PServer.
- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) lists checked firmware builds, and [docs/RELEASING.md](docs/RELEASING.md) lists firmware canaries to watch before a release.
- The first screen tells a firmware that refuses the privileged service apart from one without it (a custom ROM) and from one where it does not answer, with advice for each.
- The diagnostics report adds the hidden-node file, the extras baselines, the heartbeat's age and generation, the Bluetooth bounce counters, the hook event log, the firmware build (`ro.build.display.id`), the SELinux mode, and the privileged service's status. Bluetooth addresses stay masked.

### Changed

- Dock Pads 2–4 now use the standard gamepad layout. A pad that reports its right stick and triggers the other way (many Xbox-style pads on Linux) now lands on the Dock Pad's right stick and triggers, with full trigger travel. If you set up Players 2–4 in an emulator before, check the right stick and triggers there once.
- Fix Button Mapping moved from Settings to Test on each controller. Settings no longer has a Controls section.
- The app is restyled: settings in grouped panels with divided rows, one compact button style, a slimmer left rail, smaller headings, and a muted slate blue used only for focus, toggles and the main button. Help, Controllers and setup use the same layout, and each controller's Test button sits beside its select.
- The app asks for notification permission only when you tap Turn On in setup or Settings, not at every start, so notifications you turned off in Android stay off.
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
- The Dock tab's Display, Forwarding and Controllers pills are one Dock Status line in plain words, such as "Ready. Plug in your TV." or "Playing with 8BitDo Pro 2".
- Settings is grouped as Controllers, Notifications, Advanced and Troubleshooting. Advanced holds the TV connect and disconnect delays (moved from the Auto-Close tab, since they apply to every dock) and Retroid Gamepad Takeover (moved from Extras). Troubleshooting holds the Built-In Controller select (the same dropdown as the Controllers tab), logs and Reset. Clear Logs asks before deleting the log.
- Packs can name a `requiresPresentProp` for an extra. On firmware where that property is unset, the extra is hidden and never applied. Run Fan Faster requires `persist.vendor.fan.mode`, which `RP6_V1.0.0.406_20260616` does not have.
- Packs can mark an extra `"advanced": true` to list it under Settings → Advanced instead of the Extras tab.
- Screenshot tests capture whole panes instead of cropping them.

### Fixed

- Automatic Forwarding, Use Built-In Controller While Docked and the stored TV/handheld override are replaced by the one Dock setting. Settings migrate once (schema 3): a stored override decides the choice, otherwise Automatic Forwarding does, and the old keys and rumble settings are deleted. A stale override can no longer keep forwarding on after Automatic Forwarding is turned off.
- The Bluetooth reconnect bounce runs only while playing with your controller, never with the Retroid's buttons.
- The Built-In Controller select in Settings works without turning anything else off first.
- Dock extras and Auto-Close follow the real dock and undock instead of the controller mode. A pad dropping, switching to the built-in controller, or turning the app on or off while docked no longer closes emulators or posts a dock notice, and docking with no controller connected applies dock extras.
- Uninstalling (or Clear storage) while docked no longer leaves dock extras such as Run Fan Faster applied. While any extra is applied, a small keeper (`input_mirror --keeper`, no devices held) watches for the app's data to disappear and writes the saved values back. You no longer need to turn the app off before uninstalling.
- Long privileged commands no longer fail silently. The root service ignores commands over about 250 bytes, so those now run from a script.
- Pack problems are no longer dropped silently: a hook with no type or a bad list entry used to vanish from its pack without a word.
- The old favourite and priority-list settings are no longer written alongside the slots, so they cannot drift from them.
- With two copies of the app installed, one no longer deletes the other's privileged read files or ends its daemon-start wait early, and the Select+Start hold skips both.
- Reset no longer starts forwarding straight away on a docked handheld. RP6 Dock Doctor stays off after a reset until you turn it on. Finishing setup afterwards turns it back on.
- ARMSX2 now appears on the Auto-Close tab. Its pack named AetherSX2's package; it now matches the Play Store (`come.nanodata.armsx2`) and GitHub (`com.armsx2`) builds, and AetherSX2 / NetherSX2 has its own entry.
- The app log no longer fills with a rumble line on every supervisor tick, which pushed useful history out of shared reports.
- Dock notices, pack problems and the "stuck" warning no longer replace each other in the notification shade.
- Errors on the controller setup screens and the Automatic Forwarding message are translatable strings instead of hardcoded English.
- Messages from the main screen (for example a failed switch or save) now appear as a snackbar. They were set but never shown. Settings results use the same snackbar instead of a toast, and each message shows once.
- Map Controls is only enabled while your controller is forwarding, and says why when it is not.
- Help has a "Dock Pad 2, 3 or 4 Doesn't Show Up" entry.
- Virtual Mouse copy says to hold Select + R3 for half a second, which the daemon requires, and mentions right-stick scrolling.
