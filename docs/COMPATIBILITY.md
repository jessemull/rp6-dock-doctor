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

| Firmware | Extra | Property | Present | Effect on hardware |
|---|---|---|---|---|
| `RP6_V1.0.0.406_20260616` | Run Fan Faster | `persist.vendor.fan.mode` | No, so the extra is hidden | Not checked |
| `RP6_V1.0.0.406_20260616` | Retroid Gamepad Takeover (Settings → Advanced) | `persist.sys.retroid.gamepad_takeover` | Not recorded | Not checked: M5 is still open |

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
