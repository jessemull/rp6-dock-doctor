# Dock Pad Swap

**Dock your Retroid Pocket 6, pick up Bluetooth pads, and play — including local multiplayer — without remapping every emulator.**

Fork of [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer) (GPL-2.0), extended for RP6 with:

- Auto swap when an external display connects / disconnects
- Manual TV-pad / Handheld toggle (notification, Quick Settings tile, and Settings)
- Players 1–4 (P1 mirrored onto the built-in pad; P2–P4 as stable virtual pads)
- Test rumble to real controllers via the daemon (full game→pad rumble bridging is firmware-limited on RP6)
- Allowlisted emulator restart hooks and optional Retroid system extras
- Data packs for devices / emulators (device and emulator lists live in JSON packs)

## What this is not

It does **not** fix the RP6 USB-C DisplayPort hotplug bug. If HDMI fails after undock, reboot with the dock attached (firmware issue).

## Requirements

- Retroid Pocket 6 (Android 13) with stock `PServerBinder` (no Magisk / root)
- External display (USB-C hub / dock + HDMI)
- Bluetooth or USB gamepads

## Bluetooth reconnect (important)

While docked with automatic mirror on, if a **configured** pad (favourite, manual pick, or priority list) is fully disconnected, the app may bounce the Bluetooth adapter (`cmd bluetooth_manager disable` / `enable` via PServer). That briefly drops **every** Bluetooth device on the handheld (headphones, other pads, etc.), not only the missing gamepad. At most a few bounces per boot. Turn off the master switch or automatic mirror to disable this.

## What runs as root (PServer)

Through Retroid’s `PServerBinder` the app can:

- Start/stop the native input-mirror daemon and write its config / control fifo
- Hide and restore `/dev/input` nodes the daemon mirrors or virtualizes
- Run allowlisted pack hooks: `setprop`, `settings put`, `am force-stop`, and app launches for opted-in emulator packages
- Bounce the Bluetooth adapter as described above

Nothing else is sent as free-form shell from pack JSON.

## Install

1. Download the APK from [Releases](../../releases).
2. Install, open once, allow notifications, turn on automatic mirror.
3. Optionally pick pad priority and emulator restart hooks in Settings.

## Development

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="$HOME/Library/Android/sdk"

# App
./android/gradlew -p android :app:assembleDebug
adb install -r ./android/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.jessemull.dockpadswap/com.odininputmirror.MainActivity

# Native daemon (only when android/app/src/main/native/*.c changes)
./scripts/build-input-mirror.sh
./scripts/check-input-mirror-sync.sh
```

Pack authoring: [docs/PACKS.md](docs/PACKS.md). Internals: [docs/TECHNICAL.md](docs/TECHNICAL.md).

Release: push a `v*` tag; GitHub Actions builds a signed APK when keystore secrets are set (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`).

## License

[GNU General Public License v2.0](LICENSE). See [NOTICE.md](NOTICE.md) for upstream and third-party attribution.
