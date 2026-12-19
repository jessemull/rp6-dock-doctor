# Security

## Reporting a vulnerability

Please report security issues through [GitHub private vulnerability reporting](https://github.com/jessemull/rp6-dock-doctor/security/advisories/new) for this repository. Do not open a public issue for exploitable problems.

Include enough detail to reproduce the issue and, if you can, a suggested fix. We will acknowledge reports as soon as we can and coordinate disclosure.

## Scope

In scope for this project:

- Commands executed as root through Retroid `PServerBinder`, including allowlisted pack hooks and Bluetooth adapter control.
- Reads and writes involving `/dev/input` and the `input_mirror` daemon (hide/restore, `EVIOCGRAB`, virtual uinput devices, the control fifo).
- The native daemon binary bundled in the APK (integrity checks, build hardening, unsafe C behaviour).
- Release APK signing, the release workflow, and CI handling of signing material (nothing in the repo should contain keys or keystores).

Out of scope:

- Bugs in upstream Android, Retroid firmware, or third-party emulators that do not involve this app's privileged surface.
- Social engineering or physical device theft.
- Issues that require a modified OS image (Magisk, custom ROM) unless the same behaviour is reachable on stock firmware.

## Supported versions

Security fixes are applied to the latest release on the `main` branch. Older tags may not receive backports unless noted in the advisory.