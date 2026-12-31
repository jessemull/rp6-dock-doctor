# On-device checklist (DEV)

**Review kinds:** pr, repo
**Applies when:** the inventory says "Device gate: required", meaning a file that ships in the APK is in scope. When the device gate is `not-applicable`, mark every DEV criterion `not-applicable` with the same reason.
**Policy:** `docs/TECHNICAL.md` (Testing).

## How to review

Run this on the Retroid Pocket 6 over wireless debugging (`adb pair`, then `adb connect` to the port `adb mdns services` shows). Install over the existing app; do not uninstall first, because update continuity is part of what is tested.

```bash
cd android && ./gradlew assembleDebug -PforceDock=false
adb -s <ip:port> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <ip:port> logcat -c
```

Some steps need the owner's hands (plugging the display, turning pads on and off). Ask for them and record what was observed; do not mark a step passed that was not done. Record the `device` gate as `passed` (exit code 0) only when every MUST below passed, `failed` (exit code 1) when one failed, and `not-run` when the device or the owner was unavailable.

## Criteria

- **DEV-01** (MUST) The build installs over the previous version and launches, and the app reports PServer as available. Verify: the install output and the app's status screen.
- **DEV-02** (MUST) With a display connected, the external pad drives P1 as the built-in controller, and with no display the built-in controls are untouched. Verify: owner observation plus `adb shell getevent -i`.
- **DEV-03** (MUST) Extra pads appear as `Dock Pad 2`–`4` and map one to one in a multiplayer game or the app's controller test. Verify: owner observation.
- **DEV-04** (MUST) Unplugging the display stops mirroring and every external pad is visible to Android again, with no node left hidden. Verify: `adb shell ls -l /dev/input` before and after.
- **DEV-05** (MUST) After a reboot, pads that are on reconnect without opening Settings, and Bluetooth bounced at most three times. A pad that was not connected in the dock session is not expected to reconnect. Verify: owner observation and `adb logcat -d | rg -i "BondedGamepad|bounce"`.
- **DEV-06** (MUST) Killing the root daemon mid-session leaves no controller hidden after the next supervisor tick. Force-stopping the app is not a substitute: the daemon runs under PServer, not in the app's process. Verify: `./scripts/device-check.sh pserver exec 1 'kill -9 $(pidof input_mirror)'`, then `adb shell ls -l /dev/input` and the hidden-state file; repeat with a force-stop followed by opening the app.
- **DEV-07** (SHOULD) Changing a live setting applies without a daemon restart: the heartbeat's generation advances. Verify: `adb shell run-as com.jessemull.rp6dockdoctor.debug cat files/input_mirror.heartbeat`.
- **DEV-08** (SHOULD) No new errors appear in logcat or the daemon log during the run. Verify: `adb logcat -d` filtered to the app, and `files/input_mirror.log`.
- **DEV-09** (SHOULD) When GATE-11 applies, the release build installs and PServer still works after R8. Verify: install the release APK and repeat DEV-01.
- **DEV-10** (SHOULD) Within ~20s after reboot with the dock attached and auto-mirror on, the supervisor does not auto-start mirroring while pads are still reconnecting (`BootGrace` in logcat). Verify: reboot, leave the app closed, `adb logcat -d | rg 'BootGrace|Supervisor'`.
- **DEV-11** (SHOULD) With the master switch off, mirroring stays off after undock and the Quick Settings tile is unavailable and ignores taps. Verify: owner observation; `InputMirrorBootReceiver` and supervisor need no open app (see DEV-05).
- **DEV-12** (SHOULD) Quick Settings tile switches between "My controller" and "Retroid's buttons" when docked and master is on; its subtitle matches the effective mode. Verify: owner observation (`Rp6DockDoctorTileService.tileState`).
- **DEV-13** (SHOULD) Settings screen: toggles and steppers apply without restarting the app; master-off greys dock-pad controls; Share / Save diagnostics and Clear logs complete or show an error line. Verify: owner observation; focus moves predictably on D-pad between controls.
- **DEV-14** (SHOULD) Opening the app after boot refreshes the device list without waiting a full supervisor idle interval (`MirrorStateStore` wake on Activity visible). Verify: reboot, open app, list populates within one tick.
- **DEV-15** (SHOULD) The app answers quickly. Time each three times and record the slowest: the mapping screen ready within 1 s of Map; Test and Press to Map within 0.3 s, with no loading state; each tab drawn within 0.5 s; a controller usable within 3 s of docking, with the connect delay at its default. Nothing blanks or jumps as a screen loads. A PR review times only the actions it can affect. Verify: `adb logcat -d | rg "ready in"` for the mapping screen and Press to Map, whose lines give the whole time from the press, and `adb shell screenrecord`, stepped frame by frame, for the rest.

## Automatic-fail signals

- Any MUST step marked passed without the owner's observation or a command result.
- A controller left hidden after undock or a daemon kill.
