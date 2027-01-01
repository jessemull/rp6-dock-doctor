# Roadmap

Planned work for RP6 Dock Doctor. Nothing here has a release date, and nothing here is in the app yet.

Steps 1–5 come before the stable v0.2.0 release, in this order. Per-game mappings come first after it.

## 1. Controller battery

- **Battery level.** Show the level of each Bluetooth LE controller that reports one, such as the Xbox Wireless Controller.
- **Low battery.** Say when one runs low.

**Done when:** the level shows while docked, and a controller that reports none shows nothing.

## 2. Rumble

- **Rumble on Controllers 1–4.** Game vibration reaches the controller in your hands instead of staying on the Retroid.
- **Rumble strength.** Set how strong it is, or turn it off.
- **Rumble test.** Check that a controller can rumble from inside the app.

**Approach:** Player 1 uses a virtual device that receives Android's vibrations. The Dock Pads for Players 2–4 gain rumble support and pass it to their own controllers.

**Watch for:** Android may send Player 1's vibration to every controller that can rumble. Prototype this before building the rest.

**Done when:** each controller rumbles only for its own player, and the Retroid's vibration setting is always put back.

**Reference:** Docking Enhancer (GPL-2.0), [rumble_sink.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/rumble_sink.c), [pad_out.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/pad_out.c) and [vibrate_setting.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/vibrate_setting.c).

## 3. Shortcuts and tuning

- **Shortcuts on every controller.** Controllers 2–4 get them too, not only Controller 1.
- **Custom shortcuts.** Choose the buttons for each one.
- **More actions.** Take a screenshot, open recent apps, change the volume and control media.
- **Extra buttons.** Give the remaining spare buttons, such as a third and fourth paddle, something to do.
- **Dead zones and stick curves.** Tune how each controller's sticks respond.
- **Rapid fire.** Repeat a button while it is held.
- **D-pad as stick.** Use the D-pad in games that only read the left stick.

**Watch for:** this and rumble both change the daemon, so they are built one after the other.

**Done when:** every shortcut can be changed, conflicts are pointed out, and a controller nobody has tuned behaves as it did before.

**Reference:** Docking Enhancer, [combos.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/combos.c) and [ExtraButtons.kt](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/domain/src/main/java/com/odininputmirror/domain/profile/ExtraButtons.kt).

## 4. Quick menu

- **A menu over the game.** Open it from the controller to change brightness, volume, rumble and dock settings, and to see each controller's status.

**Watch for:** it needs Android's permission to display over other apps. If the menu stops, the buttons must go back to the game.

**Done when:** it works entirely by controller, over a running game, on the TV.

**Reference:** Docking Enhancer, [quick_menu.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/quick_menu.c) and [OverlayQuickMenu.kt](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/java/com/odininputmirror/quickmenu/OverlayQuickMenu.kt).

## 5. Videos and release

- **Full device testing.** Run every device suite, plus all the manual checks in [DEVICE_TESTING.md](DEVICE_TESTING.md).
- **Demo videos and screenshots.** Show docking, picking up a controller and a second player joining, with short clips of rumble, dock settings and the quick menu.
- **README.** Put the main video at the top and update the comparison with Docking Enhancer.
- **Stable v0.2.0.** Publish it, announce it and send it to handheld setup guides.

## After the release

- **Per-game button mappings.** Give one game its own button layout without changing it in other apps. Reference: OdinTools (MIT), [ForegroundAppWatcherService.kt](https://github.com/langerhans/OdinTools/blob/0eaf493/app/src/main/java/de/langerhans/odintools/service/ForegroundAppWatcherService.kt).
- **More devices.** The Retroid Pocket 5, whose controller IDs are already in the app, and the Retroid Pocket Nova, whose IDs have to be read from a real one. Each needs a device pack and testing on the device. Merging the handheld profile table with the device packs' model matching comes with this, so that adding a handheld takes one definition.

These depend on what people ask for:

- **Wider controller support.** Read controllers through SDL3, for pads the Retroid's kernel does not support.
- **PlayStation touchpad as a mouse.** Move the pointer with the touchpad.
- **Gyro.** Send a controller's motion to emulators that support it.
- **TV resolution.** Choose the output resolution, with an automatic undo if the picture is lost.
- **Macros.** Play back a recorded sequence of presses.
- **Press L + R to become Player 1.** Pick Player 1 from the controller itself.
- **Pairing in the app.** Pair a controller without opening Bluetooth settings.
- **Translations.** Use the app in languages other than English.
- **Battery for PlayStation and Nintendo controllers.** They report it through the kernel, which needs a controller of each to test with.
