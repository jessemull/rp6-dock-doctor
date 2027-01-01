# Compatibility

RP6 Dock Doctor runs everything privileged through the stock firmware's `PServerBinder` service.
Whether it works on a handheld comes down to the firmware build, not the app version: an update that
removes the service, or locks it down, stops the app on that build. This page lists what has been
checked.

To add a row, file a [device report](https://github.com/jessemull/rp6-dock-doctor/issues/new?template=device_report.yml)
([template](../.github/ISSUE_TEMPLATE/device_report.yml)). Attach a diagnostics report from
Settings: it carries the firmware build, the fingerprint, the SELinux mode and the privileged
service's status, with Bluetooth addresses masked.

## Checked builds

Each release candidate gets its own row once the manual list in
[DEVICE_TESTING.md](DEVICE_TESTING.md) has been run on that build. A row that only ran the
automated checks says so.

| Device | Firmware (`ro.build.display.id`) | Android | SELinux | PServerBinder | App version | Result | Checked |
|---|---|---|---|---|---|---|---|
| Retroid Pocket 6 | `RP6_V1.0.0.406_20260616` | 13 | Permissive | Present, answers | 0.2.0 (dev) | Works: automated device checks pass | 2026-12-19 |

## Dock extras per build

An extra that names a `requiresPresentProp` in its pack is hidden, and never applied, on a build
where that property is unset. Whether an extra that does apply has a visible effect still needs a
person with a dock ([DEVICE_TESTING.md](DEVICE_TESTING.md) M5).

| Firmware | Extra | Setting or property | Effect on hardware |
|---|---|---|---|
| `RP6_V1.0.0.406_20260616` | Retroid Gamepad Takeover (Settings → Advanced) | `persist.sys.retroid.gamepad_takeover` | Not checked: M5 is still open |
| `RP6_V1.0.0.406_20260616` | Performance | `performance_mode` and `persist.vendor.debug.mode` | Raises the lowest speeds, not the highest. For Standard, Performance and High Performance the fastest core idles at 1.84, 2.48 and 3.19 GHz. One GameNative game ran at the same speeds in every mode. Emulators not checked. |
| `RP6_V1.0.0.406_20260616` | Fan | `fan_mode`, `fan_speed` | Works. Quiet about 4200 rpm, Smart about 3600 when cool, Sport about 7200. Customize at 0, 50 and 100 gives about 7000, 9900 and 12000. Off stops it. |
| `RP6_V1.0.0.406_20260616` | Refresh Rate | `min_refresh_rate`, `peak_refresh_rate` | The TV stays at 60 Hz, but frame timing changes. In one game, two runs each: at 60 Hz about 1% uneven frames and 46 ms of delay, at 120 Hz 15–20% and 5–12 ms. |
| `RP6_V1.0.0.406_20260616` | Charge Separation | `is_charging_separation` | Works: the battery went from charging at about 3 A to 0, still on dock power. |
| `RP6_V1.0.0.406_20260616` | Turn Off Stick Lights | `joystick_light_enabled` | Works: seen to go off on docking and come back after undocking |
| `RP6_V1.0.0.406_20260616` | Turn Off Vibration | `vibrate_on` | Works: test vibrations were not felt with it on, and were with it off. Rumble in a game not checked. |
| `RP6_V1.0.0.406_20260616` | Do Not Disturb | `zen_mode`, set with `cmd notification set_dnd` | Works: a test notification was silent with it on and heard with it off. A Do Not Disturb schedule that starts while docked is ended for that night by undocking. |

The firmware sets the fan itself within 0.3 seconds of a performance change: Quiet for Standard, Smart
for the other two. It also sets the fan to Smart each time the battery starts charging, which a powered dock
causes. The app writes the fan again after both. Retroid's L2/R2 mode is not an extra, because
it changes only the Retroid's own triggers, not those of a controller being forwarded.

## Controller batteries

The controllers checked so far. Any other Bluetooth LE controller that reports a level shows it too.
PlayStation and older Nintendo controllers report theirs another way, which the app does not read yet.

| Controller | Connection | Battery level | Checked |
|---|---|---|---|
| Xbox Wireless Controller (`045E:0B13`) | Bluetooth LE | Reported, also while docked | 2027-01-01 |
| 8BitDo N30 Pro 2 | Classic Bluetooth | Not reported | 2026-12-31 |

## What the app says when the service is missing

The first screen tells these apart, because the advice differs:

| Privileged service | Likely cause | What the app says |
|---|---|---|
| Absent | A custom ROM, or a device that never shipped it | The firmware does not include the service; stock Retroid firmware has it. |
| Access denied | A firmware update that locked the service down | The service is there but refused the app; check this list before updating further. |
| Not responding | The process behind the service is gone (seen on the AYN Odin 2 Mini) | Reboot and try again. |

A lookup that SELinux refuses returns nothing rather than an error, so the app can only tell "access
denied" from "absent" when the service list is readable or the service itself throws a security
error. Otherwise a locked-down service reads as absent; the diagnostics report still records the
SELinux mode and firmware build.

Before a release, maintainers also watch the canaries in [RELEASING.md](RELEASING.md#firmware-canaries)
for news of a firmware update that changes `PServerBinder`.
