# Recovery

How to put the handheld back the way the firmware left it, and what each way out of the app does and
does not undo.

## What the app changes

While it runs, RP6 Dock Doctor changes four things outside its own data:

| Change | Where it lives | Undone by |
| --- | --- | --- |
| The `input_mirror` daemon | A process started through PServer | Undock, Turn Off, Reset |
| Hidden controller nodes | `/dev/input/event*` nodes unlinked while forwarding | The daemon on exit, the heal step, a reboot |
| Dock extras | System settings and `persist.*` properties from the device pack | Undock, Turn Off, Reset |
| Bluetooth bounce | The adapter, briefly off | The bounce itself, or the next start after an interrupted one |

Dock extras survive a reboot, and so does Bluetooth left off by an interrupted bounce, which the app
turns back on the next time it runs. Everything else does not.

## Turn Off

Turning off **Enable RP6 Dock Doctor** on the Dock tab undoes all four, working only from what the app
saved:

1. Turns the master switch off, so the supervisor does not start forwarding again.
2. Stops this app's daemon and confirms that daemon is no longer running.
3. Runs the heal now, ignoring its retry backoff, and confirms the hidden-node file is empty.
4. Writes back each saved dock extra and reads it back to confirm.
5. Turns Bluetooth back on if a bounce was interrupted, waiting up to ten seconds.

Every step runs even if an earlier one fails. When a step fails, the app shows each step's outcome.
If PServer does not answer, nothing can be undone and it says so: turn it on and off again after a
reboot. No app is closed, even while docked; only a real dock or undock runs Auto-Close.

Your settings stay. Turn RP6 Dock Doctor back on from the Dock tab when you want it.

**Reset Everything** (Settings → Reset) turns off the same way first. If the daemon, the hidden nodes, or an extra could not be undone,
Reset stops there: forwarding stays off and no settings are cleared. When it finishes, settings are
back to defaults except that RP6 Dock Doctor stays off, even while docked, until you turn it on from
the dock tab.

## Force stop

Force stop kills the app, not the daemon: the daemon runs under PServer and keeps forwarding, with
the external pad's node still hidden. Nothing supervises it until the app starts again. Open the app
(or reboot) and it picks the daemon back up; Turn Off stops it.

## Uninstalling

You can uninstall at any time, docked or not.

Uninstalling deletes the app's data. The daemon notices its heartbeat file is gone, exits within a
few seconds, and restores the nodes it hid. While a dock extra is applied, a small keeper process
also runs; when the app's data disappears it writes back the values those extras replaced, then
exits. The same happens after **Clear storage**.

## Going back to an older version

`versionCode` only ever increases, and Android refuses to install a lower one over a higher one. The
supported path is:

1. Uninstall.
2. Install the older APK.

Saved data is forward-only: settings written by a newer build are not guaranteed to load in an older
one, so do not try to carry them back.

## Manual recovery

When the app cannot be opened or PServer does not answer:

- **Reboot.** This ends the daemon and recreates every `/dev/input` node, so hidden controllers come
  back. Dock extras do not change.
- **Rotation and screen timeout** are ordinary system settings. With `adb`:

  ```sh
  adb shell settings put system accelerometer_rotation 1
  adb shell settings put system screen_off_timeout 1800000
  ```

  Or change them in Android's Display settings.
- **`persist.sys.retroid.gamepad_takeover`** and **`persist.vendor.fan.mode`** are system
  properties that `adb shell` normally cannot write. Open the app and turn it off, which writes
  them back through PServer.
- **Bluetooth** left off: turn it on from quick settings.

To see what the app thinks is still applied, share a report from Settings (Troubleshooting → Share
Report). It carries
the hidden-node file, the saved extras baselines, the daemon's heartbeat age and generation, the
Bluetooth bounce counters, and the hook event log, which lists each extra applied and restored. It
also names the firmware build, the SELinux mode and whether the privileged service answers.
Bluetooth addresses in it are replaced by short hashes.
