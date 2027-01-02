# Recovery

How to put the handheld back the way the firmware left it, and what each way out of the app does and
does not undo.

## What the app changes

While it runs, RP6 Dock Doctor changes four things outside its own data:

| Change | Where it lives | Undone by |
| --- | --- | --- |
| The `input_mirror` daemon | A process started through PServer | Undock, Turn Off, Reset |
| Hidden controller nodes | `/dev/input/event*` nodes unlinked while forwarding | The daemon on exit, the heal step, a reboot |
| Dock extras | System settings, `persist.*` properties from the device pack, and Do Not Disturb | Undock, turning the extra off, Turn Off, Reset |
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
the Dock tab.

## Force stop

Force stop kills the app, not the daemon: the daemon runs under PServer and keeps forwarding, with
the external pad's node still hidden. Nothing supervises it until the app starts again. Open the app
(or reboot) and it picks the daemon back up; Turn Off stops it.

## Uninstalling

You can uninstall at any time, docked or not.

Uninstalling deletes the app's data. To keep your settings, choose Save Backup in Settings first: the file
stays in your Downloads folder. The daemon notices its heartbeat file is gone, exits within a
few seconds, and restores the nodes it hid. While a dock extra is applied, a small keeper process
also runs; when the app's data disappears it writes back the values those extras replaced, then
exits. The same happens after **Clear storage**.

## Going back to an older version

`versionCode` only ever increases, and Android refuses to install a lower one over a higher one. The
supported path is:

1. To keep your settings, choose Save Backup in Settings.
2. Uninstall.
3. Install the older APK, and choose Restore Backup in its Settings.

Saved data is forward-only. A backup from a newer version is refused when its format or settings are
newer than the older build's, and a build from before Save Backup cannot read one at all. Either way
nothing is changed, and you set the app up again.

## Manual recovery

When the app cannot be opened or PServer does not answer:

- **`persist.sys.retroid.gamepad_takeover`** and **`persist.vendor.debug.mode`** (the performance
  mode) are system properties that `adb shell` normally cannot write, and they survive a reboot.
  Try these in order, **before rebooting**:
  - If the app opens and PServer answers, Turn Off writes them back.
  - If not, and the keeper is still running (`adb shell pidof rp6dd_keeper` prints a number), use
    Android Settings > Apps > RP6 Dock Doctor > Storage > **Clear storage**, or uninstall the app.
    The keeper does not need PServer to answer again: it writes the saved values back itself. This
    also erases the app's settings.
  - If there is no keeper, reboot and try Turn Off again, in case PServer answers after the restart.
  - Otherwise the app cannot restore them. Change them in the firmware's own settings if your build
    offers those controls; a factory reset also clears them.
- **Then reboot.** This ends the daemon and recreates every `/dev/input` node, so hidden
  controllers come back. Dock extras do not change. Do this after the properties item above: a
  reboot also ends the keeper it relies on.
- **Rotation** is two ordinary system settings, both changed by Lock to Landscape: whether the screen
  rotates by itself, and the way it is turned when it does not. To let it rotate again, with `adb`:

  ```sh
  adb shell settings put system accelerometer_rotation 1
  ```

  If you keep auto-rotate off, set landscape instead, as Lock to Landscape does:

  ```sh
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 1
  ```

  Or change it in Android's Display settings.
- **Fan, performance, charge separation and stick lights** can be changed back in Retroid's quick
  settings and Handheld Settings, and **vibration, refresh rate and Do Not Disturb** in Android's
  Settings.
- **Bluetooth** left off: turn it on from quick settings.

To see what the app thinks is still applied, share a report from Settings (Troubleshooting → Share
Report). It carries
the hidden-node file, the saved extras baselines, the daemon's heartbeat age and generation, the
Bluetooth bounce counters, and the hook event log, which lists each extra applied and restored. It
also names the firmware build, the SELinux mode and whether the privileged service answers.
Bluetooth addresses in it are replaced by short hashes.
