# Device testing

## Automated

Build the debug APK (`./android/gradlew -p android :app:assembleDebug`) and install it
(`com.jessemull.rp6dockdoctor.debug`) on the handheld. The update check reinstalls that file, so it
must exist locally:

```bash
scripts/device-check.sh all
```

Every line should say PASS. These checks do not dock, touch Bluetooth, or need a controller.

### End to end

These runs are optional and take several hours.

`scripts/e2e/` runs the app through dock and controller scenarios with a simulated TV and virtual
controllers. It needs the debug build installed, the handheld undocked and on its charger, every
real controller off, and nobody using it. It includes the checks above.

```bash
python3 scripts/e2e/run.py all        # or: list, or the names of some suites
python3 scripts/e2e/run.py restore    # after an interrupted run
```

The device tests find a control by its fixed ID, not its words. A control one of them uses gets an ID in `ui/TestIds.kt` and the same one in `scripts/e2e/ids.py`.

`all` leaves out three suites that run only when named: `soak` (an hour docked), `performance` (see
[Performance](#performance)) and `upgrade` (from the last release candidate; its file says which two
APKs it needs).

A run backs up the app's data and the settings it changes first, and puts them back afterwards. It
does not reboot the handheld. Screenshots of failures are written to `scripts/e2e/.out/`. A simulated
display and `uinput` pads are not the real thing, so the manual checks below still apply.

Every suite starts undocked, with the harness's test settings (a finished setup, not a new install's
defaults), the app's permissions granted and the handheld's settings as they were before the run.

### Release APK

A release APK has its own short check, which builds the APK unless you give it one:

```bash
python3 scripts/e2e/release_smoke.py
```

Building needs `ANDROID_HOME`. Without `android/keystore.properties` the build is signed with the
Android debug key, which proves the minified app but not the release signature.

### Performance

Two runs, a few minutes each, with the same rules as the end-to-end runs: undocked, on the charger,
real controllers off, and nobody using the handheld. Compare the numbers with the same run on the
commit before, on the same handheld.

```bash
python3 scripts/e2e/run.py performance
python3 scripts/e2e/app_speed.py
```

- `performance` uses the installed debug build. It counts root commands undocked and docked, shows the
  processor time of the app, its root commands and the daemon, and times forwarding. The debug build is
  slower than a release, so its processor time is an upper limit.
- `app_speed.py` builds the app as a release that can be traced, and installs it as its own app
  (`com.jessemull.rp6dockdoctor.benchmark`) beside the others. It times opening the app and its frames
  while changing tabs, counts the root commands of both, and removes that app afterwards. The RP6
  screen runs at up to 120 Hz, which leaves 8 ms a frame.

Both read `atrace`. Macrobenchmark needs Perfetto, which records nothing on the RP6's firmware.

Neither runs a game. To see what the app costs one, play the same scene docked with the master switch on
and then off, and compare frame times.

## Manual

Run these in one session before a release. Each needs hands on the device, a dock, or a
controller, so the script cannot do them.

| # | Check | Steps | Expected |
|---|---|---|---|
| M1 | Dock, one pad | Dock with one Bluetooth pad connected. Play, then undock. | Forwarding starts and Player 1 works. After undock the built-in controls work. |
| M2 | Players 2-4 | Dock with two to four pads. | Each pad gets the slot shown in Controllers. |
| M2b | Players 2-4 without Controller 1 | Assign Controllers 1, 2 and 3. Dock with only Controller 2 on, then turn on Controller 3, then Controller 1. | Dock Pad 2 appears with Controller 1 off and the Dock tab says Players 2–4 are playing. Controller 3 joins without Dock Pad 2 dropping. Controller 1 joins as Player 1 (the Dock Pads reconnect once). |
| M2c | Map buttons on Player 2 | Assign a pad to Controller 2 and dock. On the Controllers tab, choose the gamepad button on Controller 2. Press each button, then change two buttons and map again. Open an emulator's input settings for Player 2. | Each press lights up the right control. After the change the two buttons are swapped on the mapping screen and in the emulator; Player 1 is unchanged. |
| M2d | Xbox-style pad as Player 2 | Assign a pad that uses the `xpad` driver (an Xbox controller over USB) to Controller 2. Dock and open its mapping screen, then an emulator's input settings for Player 2. | The right stick moves the right stick and both triggers travel fully, on the mapping screen and in the emulator. |
| M3 | Force stop during restore | Undock, then at once Settings > Apps > RP6 Dock Doctor > Force stop. Reopen the app. | Built-in controls work and no input device stays hidden. |
| M4 | Log growth | Stay docked and forwarding for about an hour. | `input_mirror.log` stays under about 1 MiB. |
| M5 | Dock settings on hardware | Dock with Use Extras on. Turn on each extra on the Extras tab in turn, and Retroid Gamepad Takeover under Settings > Advanced: watch the stick lights, listen to the fan, send a notification, start a game that rumbles, and with a part-empty battery turn on Charge Separation. Then set Fan to Sport, and after it Performance to High Performance. Undock. | Each one changes within a few seconds, without docking again. The battery stops charging. The fan stays on Sport after Performance changes. After undocking, Retroid's quick settings show the modes from before. Record what you see in [COMPATIBILITY.md](COMPATIBILITY.md#dock-extras-per-build). An extra with no effect is removed. |
| M6 | Bluetooth re-enable | Docked with a pad that drops, let the app bounce Bluetooth, and force stop it mid-bounce. Reopen. | Bluetooth comes back on by itself. |
| M7 | Reset while docked | Docked, Settings > Reset Everything. | Forwarding stays off until you turn it on. |
| M8 | Upgrade over a running daemon | Docked and forwarding on an earlier build of this app whose daemon differs, install this build over it without undocking. | Within a few seconds the old daemon is replaced once and forwarding continues. No "daemon incompatible" notification. |
| M9 | Settings from a newer version | Install a newer build, open it once, then downgrade to this one (`adb install -r -d`). Open the app. | Forwarding is off, the notification says settings are from a newer version, and a dialog offers only Reset. After Reset the app works normally. |
| M10 | Upgrade keeps settings | With slots, options and extras set on an earlier build of this app, install this build over it. | The same Player slots, options and extras are still selected. |
| M11 | No privileged service | Install on a handheld or ROM without `PServerBinder` (a custom ROM, or an emulator image), and if one is available, on firmware that refuses the app access. Open the app. | Without the service the dialog is titled "Unsupported Device" and mentions custom ROMs. On refusing firmware it is titled "Access Denied" and points at the compatibility list. Neither shows exception text. |
| M12 | Diagnostics contents | Docked and forwarding with a Bluetooth pad, Settings > Share Report. | The report has the firmware build, SELinux mode, "Privileged service: Available", a heartbeat a few seconds old with a generation, the hidden node for the pad, the extras baselines, the Bluetooth bounce counters and the hook events. No Bluetooth address appears unmasked. |
| M13 | Reboot while docked | Reboot with the dock, display and an assigned pad attached. Wait a minute, then undock. | Forwarding starts once after boot settles, with no "stalled" notification. After undock the built-in controls work and no input device stays hidden. |
| M14 | Debug beside release | Install the release and a debug build. Turn the master switch off in the debug build, then dock with a pad. Undock, swap which copy is off, and dock again. | Only the copy that is on forwards each time, and the Select+R1 hold leaves both copies running. After each undock the built-in controls work and no input device stays hidden. |
| M15 | Pad change keeps the screen | Docked, move focus to a control on Settings with the built-in pad, then connect a Bluetooth pad and switch it off again. | The app stays on Settings with focus where it was; the screen is not rebuilt. |
| M16 | TalkBack on the panes | Turn on TalkBack. Walk the rail tabs, then the Gestures and Extras toggles, then the controller menu on Controllers. | Each tab is read as a tab and says when it is selected. Each toggle is read once as a switch with its title and On or Off. The menu arrow is read as "Choose a controller". |
| M17 | Auto-Close survives a pad drop | Turn on Auto-Close for an installed emulator. Dock with a pad, open the emulator, then switch the pad off and on again. Switch to Retroid's Buttons from the notification, then back. | The emulator stays open through every step. It closes only on the next real undock. |
| M18 | Extras with Retroid's buttons | Turn on Use Retroid's Controls When Docked and Lock to Landscape. Dock with no controller connected, then undock. | Docked, the screen stays in landscape and the dock notice appears. After undock rotation works again. |
| M19 | Per-dock switch resets | Docked with My Controller set, switch to Retroid's buttons from the notification. Undock, then dock again. | The second dock plays with your controller again; the switch lasted one dock. |
| M20 | Tile and notification undocked | Undocked, open Quick Settings and the notification. | The tile is unavailable and says "Not docked". The notification has no controller switch button. Docked, both switch the controller. |
| M21 | Uninstall while docked | Docked with Lock to Landscape, Do Not Disturb, Performance set to High Performance and Fan to Sport, uninstall the app (or Clear storage). Wait a few seconds. | Rotation, Do Not Disturb, and the performance and fan modes in Retroid's quick settings are as before docking. `adb shell pidof rp6dd_keeper` prints nothing afterwards. |
| M22 | Setup after Reset | Settings > Reset Everything, then open Setup from the Dock tab and finish it. | Setup checks the device first, then Options, Gestures and Controllers. Done on Controllers turns RP6 Dock Doctor on. |
| M23 | Quick Settings steps | On Retroid firmware, follow Help's steps to add the tile, and on Android 13 or later use Add to Quick Settings on the Dock tab. | Both put the RP6 Dock Doctor tile in Quick Settings; Help's steps match the firmware's screens. |
| M24 | Long labels | Pair a controller with a long name. Check the Dock tab's status rows while playing with it, the Controller row titles with the "Choose a controller for each player" hint and the "You pressed … It is not assigned yet" line, and the Settings rows. | Nothing is cut off or overlaps at the default font size and at the largest, except that a very long name on the Dock tab's Controller row may end in "…" after two lines. |
| M25 | Map and test undocked | Undocked, connect a pad. Open its mapping screen with the gamepad button on the Controllers tab: run Press to Map, then use the live test, pushing both sticks, both triggers and the D-pad. Close the screen. | Each press lights the matching control and nothing behind the screen moves. After closing, the pad moves around the app again. A pad Android reads through its own key layout asks to be set up docked. |
| M26 | Stick rest in the docked test | Docked, open a controller's screen and, without touching the sticks first, flick each stick fully in one direction and let go. | The pushed direction lights, and nothing stays lit after letting go. |
| M27 | Button screen with the controller only | Docked, open a controller's screen and use only that controller. Open the name, layout, preset and stick menus; move with the D-pad and the left stick; choose and cancel. Run the test and leave it by holding Select + Start. Open Reset and cancel. | Only the open menu moves, one press does one thing, and closing a menu leaves the focus where it was opened from. Leaving the test opens nothing. |
| M28 | Same buttons with forwarding off | Docked, with a controller whose layout swaps the bottom and right buttons, open setup from the Dock tab. Using only that controller, turn Use Retroid's Controls When Docked on, wait a few seconds, then turn it off. Open and close Cancel's question the same way. | The same button selects before and after each switch, setup stays on Options, and the other button goes back or closes. |
| M29 | Notifications back on with a controller | Turn notifications off for the app in Android. In Settings, and again on setup's Options page, select Show Status Notification or Turn On, and turn it on using only the controller. Press down on the D-pad first. | Android's settings page for the app opens, with no permission prompt. The toggle works with the controller, and the app shows it on when you go back. |
| M30 | Player 2 with the Retroid's controls | Docked with two pads assigned to Controllers 1 and 2 and a two-player game's controller settings open. Turn Use Retroid's Controls When Docked on, then off. | With it on, the Retroid is Player 1 and Dock Pad 2 still works. With it off, the pad is Player 1 again and Dock Pad 2 still works. Android never says Controller 2 disconnected, and no button stays held. |
| M31 | Mapping screen over setup | Run setup, press the gamepad button on a controller in the Controllers step, and move in every direction on the mapping screen and in Press to Map's navigation mode. Hold L1, R1 and A while mapping. Docked with two controllers, open the mapping screen of each and move around it with the other. | The focus ring never disappears. Either controller moves around either screen, one place for each press. The hold bar reads Previous, Next and Navigate. |
| M32 | Unprofiled Linux-layout pad | Dock with a pad that has no database entry and reports its right stick on RX and RY (the app log shows no profile). Open Test, then an emulator's input settings. Repeat as Player 2. | Both triggers register as triggers and the right stick moves only the right stick. |
| M33 | Press to Map twice | On a pad with no database entry, Map it, then Map it again with the same presses. Open Test and an emulator's input settings. | Nothing changes after the second run, and Test lights the button the emulator receives. |
| M34 | Reopen keeps rotation | With Android auto-rotate off, turn on Auto-Close for an emulator, and leave it on screen. Dock and undock, once with Lock to Landscape off and once on. | The emulator opens again. Auto-rotate stays off, and with Lock to Landscape on the screen stays locked while docked. |
| M35 | Reopen after the controllers change | With Auto-Close on for an emulator left on screen, dock with a pad that is already on, undock, then dock with no pad on. | On dock the emulator opens after the pad is forwarded and lists the right controllers. On undock it opens after forwarding stops. With no pad it opens about 10 seconds after docking. |
| M36 | Newer settings with an extra applied | As M9, but with Lock to Landscape applied while docked when the older build is installed. | Within a minute the rotation setting is back to its value from before docking. |
| M37 | Reopen right after Clear storage | As M21 with Clear storage, then open the app at once. | Rotation still returns to its setting from before docking. |
| M38 | Daemon match on Android 9 or 10 | On a PServer handheld running Android 9 or 10, turn the app on and then off. | No `input_mirror` process of this app is left running. |
| M39 | USB pad keeps its slot | With another Bluetooth device paired, plug in a DualSense or DS4 that was never paired, assign it to Controller 2, unplug it and open Controllers. Then pair a pad, assign it, and forget it in Android. | The USB pad stays in its slot, also after restarting the app. The forgotten Bluetooth pad's slot is cleared. |
| M40 | Add App sees a new install | Open the Auto-Close tab, leave the app, install an emulator, and come back. Choose Add App. | The new emulator is listed. |
| M41 | Built-In Controller choices | Open Settings > Built-In Controller undocked with a pad connected, then docked with pads in Controllers 1 and 2. | Undocked every physical pad is listed and can be picked. Docked both forwarded pads are listed as In use and cannot be picked, by touch or with a controller. |
| M42 | Notices can be read and tapped | Trigger a pack problem or the stuck notice, expand it in the shade, then tap it. | The whole message is readable and the app opens. |
| M43 | TalkBack on controller menus | With TalkBack on, open each select on Controllers, Built-In Controller and the mapping screen, with one assigned pad switched off. | A select is read as a drop-down list, the chosen option as selected, and each pad as Connected or Not connected. |
| M44 | Press to Map three-way fix | On a controller the app already knows, use the browse screen to make three face buttons act as each other, then run Press to Map pressing for each prompt the button you want to be that control. Open Test and an emulator's input settings. | Each button gives what you pressed it for. A second run with the same presses changes nothing. |
| M45 | Bluetooth restart beside a wired pad | Dock with a Bluetooth pad on Controller 1 and a wired pad on Controller 2, both connected, and Bluetooth audio playing. Switch the Bluetooth pad off and wait three minutes. Then disconnect the audio device and wait a minute. | While the audio device is connected, Bluetooth is not restarted and the audio never drops. About 12 seconds after it is disconnected, Bluetooth restarts once. |
| M46 | Problems on the tab and tile | Force a forwarding problem (for example pull the controller while it starts, or leave a stuck system call), with the Dock tab and Quick Settings open. | The tab headline reads as a problem and the tile is not lit, both with the notification's words. Both clear when the notification does. Note whether the tile cuts the text short. |
| M47 | Per-dock switch across a restart | Dock, switch to the Retroid's buttons from the notification, then install an update over the app. Undock and dock again. Repeat, restarting the handheld instead of updating. | After the update the dock still plays with the Retroid's buttons, and the next dock follows the setting. After a restart it follows the setting. |
| M48 | Failed restore on undock | Only where a settings write can be made to fail: dock with a system extra on, make the write fail, and undock. | One notification: Couldn't restore your settings, with how to try again. Turn Off on the Dock tab retries. A normal undock posts none. |
| M49 | Silent service gives up | Cannot be forced on a stock RP6; on a handheld or build whose service stops answering, leave the app for over half an hour. | The status notification goes and one that can be swiped away says the app stopped. Opening the app tries again and removes it. |
| M50 | Controller sleeps on the mapping screen | Open the mapping screen for a controller and turn it off; turn it back on. Repeat while Test is running and while Press to Map is asking for a button, docked and undocked. | The line under the title says it is disconnected. Test and Press to Map grey out, a focus ring stays visible, Test ends, and Press to Map stops listening without losing what was pressed. Once the controller is back, both work and presses light. |
| M51 | Setup focus follows the page | Open setup from the Dock tab. With the controller only, press A on Get Started, Next and Next, then press Back on each page down to the first. | On every page the ring starts on Get Started, Next or Done, never on Back or Cancel. |
| M52 | Sleep while docked | Docked with Auto-Close on for an emulator left on screen. Press Power, wait a minute, wake. Sleep again, undock, then wake. | After the first wake the emulator is still running and there is no dock or undock notice. The undock during sleep restores the screen settings. |
| M53 | Button shortcuts | On a new install, dock with a pad and open any app. Hold Select + L1 for one second, then tap both briefly. Hold Select + R1 for one second, then open the app again and tap both briefly. Hold Select, L1 and R1 together for four seconds. Turn on Virtual Mouse and hold L3 + R3 for one second, twice. Repeat Select + L1 while the mouse is on. | The one-second hold goes back once and a tap does nothing. Select + R1 goes to the home screen, the app is still open in recents, and a tap does nothing. All three buttons together do nothing. L3 + R3 turns the mouse on, then off. Select + L1 also goes back in mouse mode. |
| M54 | Bluetooth Reconnect off | Turn off Settings > Advanced > Bluetooth Reconnect. Assign one Bluetooth pad to a slot on the Controllers tab, dock with Bluetooth audio playing, then switch the pad off and wait a minute. Turn the setting back on, disconnect the audio device, connect the pad, and switch it off again. | With it off, Bluetooth is not restarted and the audio keeps playing. With it on and no audio device, Bluetooth restarts about 12 seconds after the pad drops. |
| M55 | Buttons mapped to Home and Back | Docked with pads on Controllers 1 and 2, map Select to Home and Start to Back on each. Press both on the mapping screen, in Test and in Press to Map, and hold Select + R1 for two seconds in Test. Close the screen and press each in a game. Then open the mapping screen again, press the Retroid's own Home button, open a game and press each at once. Repeat after leaving from Test. | On the mapping screen, in Test and in Press to Map nothing leaves the screen. In a game Select goes home and Start goes back, on both controllers, also right after leaving the app with the mapping screen or Test open. |
| M56 | The mapping screen opens fast | Docked, open the mapping screen for a controller three times, then Test and Press to Map from it. Switch controller from the title. Repeat with a pad whose Y and X sit the other way round. | The screen is up at once and ready within a second, Test and Press to Map open with no loading state, and no tile, line or part of the drawing moves or flashes, from the second opening of each model on. |
| M57 | Controller changes mode | With a pad that has a mode switch, open its mapping screen, change the mode, and press Press to Map as soon as it is back. | The screen says "Your controller changed. Please map it again." and reads the pad again. Press to Map then works, and the saved mapping is right in a game. |
| M58 | Rear buttons M1 and M2 | Give the Retroid's own M1 and M2 different actions in its settings. Docked with a pad on Controller 1, open its mapping screen and set one button to M1 and another to M2, then press each in a game. Repeat with both stick layouts and the largest text size. Repeat the mapping and presses with a pad on Controller 2. With a pad that has rear paddles, press them untouched; with a pad whose database entry names `guide` or a lower paddle on `BTN_C` or `BTN_Z`, press that button. | With offset sticks M2 and M1 sit under the columns, M2 on the left; side by side each ends its hand's column. Offset, both columns are straight; side by side only each column's first and last tiles step in. The M1 and M2 lines stop at the drawing's lower edge with no dot, every other dot is on its button, and nothing overlaps. Each mapped button does what the Retroid's own M1 or M2 does, and so does an upper paddle. The other button does nothing. Controller 2 shows both, and its mapped buttons do what Controller 1's do. |
| M59 | New player order while playing | Docked in a two-player game with pads on Controllers 1 to 3. In the Controllers tab, swap 1 and 2, then 2 and 3, once while holding a button and a stick. Undock. | Each pad plays as its new player with that player's mapping. Android never says a controller disconnected, and nothing stays held. After undocking every controller is visible to Android again. |
| M60 | Numbers with a controller | In Settings, using only a controller, press A on minus and plus beside a delay, then hold A on one. Press A on the number, then B. Do the same with Fan Speed on the Extras tab, which shows with Fan set to Customize. Repeat docked. | A press changes a delay by 50 ms and a hold by 250 ms after the first few; the fan goes by 5. The new number is saved without another press. A on the number opens the keyboard, and B closes it with the ring still on the number. |
| M61 | Rename a controller | On the Controllers tab, choose the pencil on a controller, touch the name and type a new one, then Save. Rename it again from the mapping screen, docked and undocked, and once while it is turned off. Then choose Reset. | The on-screen keyboard opens by touch and leaves the field and buttons in view. The new name shows on the Dock and Controllers tabs and the mapping screen, and the emulator's name for it does not change. The controller still moves around the box and plays afterwards. |
| M62 | Named notices | Docked with two controllers, turn the second off, wait five seconds and turn it on again. Do the same with the only controller. Then undock and dock with both on. | One message for each change: the name and player as it connects, the name alone as it disconnects. With the only controller, no "activated" or "deactivated" shows as well. Undocking and docking say only those two. |
| M63 | Backup across a reinstall | With names, players, button maps, Auto-Close apps and extras set, choose Save Backup. Uninstall, install again, finish setup and choose Restore Backup. Copy a text file named `bad.json` into `Download/Rp6DockDoctor` and open the list again. Use only a controller. | Everything is back, and a docked controller plays with its button map. The app stays on or off as it was. The bad file is not in the list. |
| M64 | Controller battery | Docked with an Xbox Wireless Controller and a controller that reports no battery, such as an 8BitDo in Xbox mode. Open the Dock and Controllers tabs. Hold a stick and press buttons in a game while opening the app again after a minute. Turn the Xbox controller off and on. Then dock with a controller at 15% or less, and turn it off and on. | The Xbox controller has a percentage on the Dock tab and a battery on the Controllers tab, beside "Controller" and its number. The other has a battery with a question mark in it, and No Battery Info on the Dock tab. No press is lost or held. The level goes when the controller is off and is back within a few seconds of it connecting. At 15% or less its battery is red, and a few seconds after "activated" one message says it is low, which does not come again. |
