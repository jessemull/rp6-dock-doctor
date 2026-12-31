# Roadmap

Planned work for RP6 Dock Doctor. Nothing here has a release date, and nothing here is in the app yet.

Steps 1–8 come before the stable v0.2.0 release, in this order. Per-game mappings come first after it.

## 1. Finish current work

- **Swap controllers without disconnecting them.** Reordering controllers, or turning Use Retroid's Controls When Docked on or off, briefly drops Controllers 2–4. This comes first, because rumble and shortcuts build on the same daemon code. ([#53](https://github.com/jessemull/rp6-dock-doctor/issues/53))
- **One D-pad press, one move.** On the mapping screens, one press can sometimes move two places. ([#56](https://github.com/jessemull/rp6-dock-doctor/issues/56))
- **Clearer Built-In Controller menu.** Show controllers that are in use, and that they cannot be chosen, instead of leaving them out. ([#55](https://github.com/jessemull/rp6-dock-doctor/issues/55))
- **Change the delay settings with a controller.** Set the connect and disconnect delays without touching the screen. ([#54](https://github.com/jessemull/rp6-dock-doctor/issues/54))
- **M1 and M2 from an external controller.** Let buttons on your controller press the Retroid's two rear buttons. ([#59](https://github.com/jessemull/rp6-dock-doctor/pull/59))
- **Light mode.** Follow Android's light and dark setting. ([#52](https://github.com/jessemull/rp6-dock-doctor/pull/52))

## 2. Dock settings

Choose how the Retroid is set up while docked. Everything goes back when you undock.

- **Stick lights.** Turn the joystick LEDs off while docked.
- **Fan.** Choose a fan mode. This replaces Run Fan Faster, which uses a property that firmware 1.0.0.406 does not have; the `fan_mode` setting is there.
- **Performance mode.** Choose Standard, Performance or High Performance.
- **Bypass charging.** Run from the charger instead of the battery.
- **Refresh rate.** Choose 60 or 120 Hz.
- **Trigger mode.** Choose analog, digital or both.
- **Vibration.** Turn the Retroid's own motor off.
- **Do Not Disturb.** Silence notifications while you play.
- **Built-in screen off.** Turn the Retroid's screen off while the TV is on.

**Approach:** extend the device packs with multiple-choice options and a check that a setting exists on the firmware. Capture and restore stay as they are.

**Watch for:** each setting must be shown to change the hardware, not only its stored value. Performance, trigger mode and vibration had no stored value on the firmware checked, so their names need confirming. Changing performance can reset the fan, so the fan is set last.

**Done when:** every setting visibly works on the Retroid and is restored after an undock, Turn Off, a crash and a reboot.

**Reference:** Nova Dock (MIT), [Retroid.java](https://github.com/bseleng/nova-dock/blob/6c41633/src/local/nova/dock/Retroid.java) and [VendorBridge.java](https://github.com/bseleng/nova-dock/blob/6c41633/src/local/nova/dock/VendorBridge.java).

## 3. More devices

- **Retroid Pocket 5.** Its controller IDs are already in the app; it needs a device pack and testing.
- **Retroid Pocket Nova.** It needs its controller IDs read from a real device, a device pack and testing.
- **One definition per device.** Merge the handheld profile table and the device packs' model matching, which are separate today.

**Done when:** adding a handheld takes one definition, and a device nobody has tested is labelled as untested.

## 4. Rumble

- **Rumble on Controllers 1–4.** Game vibration reaches the controller in your hands instead of staying on the Retroid.
- **Rumble strength.** Set how strong it is, or turn it off.
- **Rumble test.** Check that a controller can rumble from inside the app.

**Approach:** Player 1 uses a virtual device that receives Android's vibrations. The Dock Pads for Players 2–4 gain rumble support and pass it to their own controllers.

**Watch for:** Android may send Player 1's vibration to every controller that can rumble. Prototype this before building the rest.

**Done when:** each controller rumbles only for its own player, and the Retroid's vibration setting is always put back.

**Reference:** Docking Enhancer (GPL-2.0), [rumble_sink.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/rumble_sink.c), [pad_out.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/pad_out.c) and [vibrate_setting.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/vibrate_setting.c).

## 5. Everyday support

- **Update check.** See when a new version is out. This needs the internet permission, which the app does not have today.
- **Backup and restore.** Save settings, controller choices and button mappings to a file, and load them again.
- **Controller battery.** Show the level of each controller that reports one.
- **Controller notices.** Say when a controller connects, disconnects or runs low.
- **Controller names.** Give a controller your own name.
- **Bluetooth Reconnect and audio.** Do not restart Bluetooth while headphones or speakers are connected.

**Watch for:** Android cannot see a controller while it is hidden, so its battery has to be read through the privileged service.

**Done when:** a backup restores everything on a clean install, and battery shows for every controller that reports it.

**Reference:** Docking Enhancer, [battery.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/battery.c); Nova Dock, [ReleaseCatalog.java](https://github.com/bseleng/nova-dock/blob/6c41633/src/local/nova/dock/ReleaseCatalog.java).

## 6. Shortcuts and tuning

- **Shortcuts on every controller.** Controllers 2–4 get them too, not only Controller 1.
- **Custom shortcuts.** Choose the buttons for each one.
- **More actions.** Take a screenshot, open recent apps, change the volume and control media.
- **Extra buttons.** Give paddles and other spare buttons something to do.
- **Dead zones and stick curves.** Tune how each controller's sticks respond.
- **Rapid fire.** Repeat a button while it is held.
- **D-pad as stick.** Use the D-pad in games that only read the left stick.

**Watch for:** this and rumble both change the daemon, so they are built one after the other.

**Done when:** every shortcut can be changed, conflicts are pointed out, and a controller nobody has tuned behaves as it did before.

**Reference:** Docking Enhancer, [combos.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/combos.c) and [ExtraButtons.kt](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/domain/src/main/java/com/odininputmirror/domain/profile/ExtraButtons.kt).

## 7. Quick menu

- **A menu over the game.** Open it from the controller to change brightness, volume, rumble and dock settings, and to see each controller's status.

**Watch for:** it needs Android's permission to display over other apps. If the menu stops, the buttons must go back to the game.

**Done when:** it works entirely by controller, over a running game, on the TV.

**Reference:** Docking Enhancer, [quick_menu.c](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/native/quick_menu.c) and [OverlayQuickMenu.kt](https://github.com/Ezequiel-CE/Docking-Enhancer/blob/909eb6a/android/app/src/main/java/com/odininputmirror/quickmenu/OverlayQuickMenu.kt).

## 8. Videos and release

- **Full device testing.** Run every device suite, plus the manual checks for reboot, uninstall and a real dock.
- **Demo videos and screenshots.** Show docking, picking up a controller and a second player joining, with short clips of rumble, dock settings and the quick menu.
- **README.** Put the main video at the top and update the comparison with Docking Enhancer.
- **Stable v0.2.0.** Publish it, announce it and send it to handheld setup guides.

## After the release

- **Per-game button mappings.** Give one game its own button layout without changing it in other apps. Reference: OdinTools (MIT), [ForegroundAppWatcherService.kt](https://github.com/langerhans/OdinTools/blob/0eaf493/app/src/main/java/de/langerhans/odintools/service/ForegroundAppWatcherService.kt).

These depend on what people ask for:

- **Wider controller support.** Read controllers through SDL3, for pads the Retroid's kernel does not support.
- **PlayStation touchpad as a mouse.** Move the pointer with the touchpad.
- **Gyro.** Send a controller's motion to emulators that support it.
- **TV resolution.** Choose the output resolution, with an automatic undo if the picture is lost.
- **Macros.** Play back a recorded sequence of presses.
- **Press L + R to become Player 1.** Pick Player 1 from the controller itself.
- **Pairing in the app.** Pair a controller without opening Bluetooth settings.
- **Translations.** Use the app in languages other than English.
