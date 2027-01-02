# Changelog

Notable changes to RP6 Dock Doctor. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/). Release candidates (`vX.Y.Z-rcN`) are published as GitHub pre-releases and use the notes of the version they lead to.

Versions before 0.2.0 were released by upstream [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer).

## [Unreleased]

## [0.2.0] - Unreleased

First release of the RP6 Dock Doctor fork. Changes are listed against Docking Enhancer v0.1.4.

### Added

- Controllers can be renamed, from the Controllers tab or the mapping screen. Only the app shows the new name; emulators keep the one they had.
- While docked, a message names each player's controller as it connects or disconnects.
- The battery level of Bluetooth controllers that report one, such as the Xbox Wireless Controller, on the Dock and Controllers tabs. PlayStation and Nintendo controllers don't show one yet. A message says when a player's controller is down to 15% while docked.
- Save Backup and Restore Backup in Settings: settings, controller choices and names, and button maps in one file under Downloads.
- Check for Updates in Settings opens the releases page in the browser. The app still has no internet permission.
- Seven dock settings on the Extras tab: Performance, Fan (with a speed for Customize), Refresh Rate, Charge Separation, Turn Off Stick Lights, Turn Off Vibration and Do Not Disturb.
- Extras apply right away while docked, one at a time, and go back on their own when turned off. Undocking puts back all of them.
- Light mode. The app follows Android's light and dark setting, and changes with it while open.
- M1 and M2 on the mapping screen, named Right Rear Paddle and Left Rear Paddle. Buttons on Controllers 1–4 can press the Retroid's rear buttons, and rear paddles listed in the controller database do so by default.
- Any button on Controllers 1–4 can be mapped to the Retroid's Home or Back on the mapping screen. Nothing is mapped to them until you choose it.
- Button shortcuts on Controller 1: hold Select + L1 for one second to go back, and Select + R1 for one second to go to the home screen. Both are on by default. Holding all three of Select, L1 and R1 does neither.
- A Bluetooth Reconnect switch under Settings > Advanced. It is on by default; turn it off to stop the app restarting Bluetooth to reconnect a dropped controller. It only restarts while docked, with no Bluetooth controller, headphones or speakers connected and the external controllers in use.
- Auto-Close can close any app you installed. Add App lists installed apps; system apps, the home screen and RP6 Dock Doctor itself are never listed, so they are never closed.
- Players 2–4 play without Controller 1. When it is off, the Dock Pads still appear, and the Dock tab says so; when it turns on, it joins as Player 1.
- A controller turned on for Players 2–4 while you play joins without interrupting the others.
- Auto-Close opens again only the chosen app that was on screen when it was closed, on a real dock or undock.
- Button mapping for all four players, from the gamepad button on each controller in the Controllers tab. The mapping screen shows what the game sees for each press, and a wrong control can be changed there.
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
- Settings → Licenses shows the notices and licence texts of what the app is built from.
- The first screen tells a firmware that refuses the privileged service apart from one without it (a custom ROM) and from one where it does not answer, with advice for each.
- The app log records Bluetooth connections and pairing, when RP6 Dock Doctor is turned on or off, button presses in the app, and how each controller's buttons are read there. Bluetooth addresses stay masked.

### Changed

- Putting connected controllers in a different player order moves them without disconnecting anyone. Games keep every controller, and only a move into or out of an empty player restarts forwarding.
- Switching Use Retroid's Controls When Docked, also from the notification or the tile, no longer disconnects Controllers 2–4 while Controller 1 is on. The exception is a Controller 1 that was turned on while the Retroid's controls were already playing: the first switch to it still restarts forwarding.
- Built-In Controller in Settings lists the controllers that are being used, marked "In use", instead of leaving them out.
- The list of buttons on the mapping screen has a label on each row and shorter names.
- The app opens faster and does far less in the background. It reads the controllers again only when something changes, so docked with nothing changing it runs about 2 privileged commands a minute.
- New app icon: a controller with a heartbeat line through it, on a blue background.
- The tab rail shows the app's name at the top and has an Exit button at the bottom, which closes the app and leaves forwarding running.
- Select + Start no longer closes the app; Select + R1 goes to the home screen instead. Virtual Mouse moved from Select + R3 to L3 + R3, held for one second.
- New application id, `com.jessemull.rp6dockdoctor`, so the app installs beside Docking Enhancer.
- The app is restyled, with a tab rail, grouped settings and a Help manual, and works fully from a controller.
- The app no longer asks for notification permission at every start. Turn On in setup or Settings opens Android's notification settings instead.

### Fixed

- Buttons and the touchscreen no longer freeze for seconds at a time while a controller that does not report its battery is connected.
- The connect and disconnect delays and the fan speed can be changed with a controller: minus and plus beside the number change it. The number still opens the keyboard.
- On the mapping screens, one D-pad press no longer sometimes moves two places.
- While docked, any connected controller can move around any controller's mapping screen, not only the one being mapped. The Retroid's own buttons can't on Controller 1's, as Android can't tell them from Controller 1.
- Long privileged commands no longer fail silently. The root service ignores commands over about 250 bytes, so those now run from a script.
- A privileged read can no longer pick up another call's output.
- Starting the forwarding daemon waits for this app's own daemon, not for any copy that happens to be running.
