# RP6 Dock Doctor

**Dock your Retroid Pocket 6, pick up Bluetooth pads, and play — including local multiplayer — without remapping every emulator.**

Fork of [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer) (GPL-2.0), extended for RP6 with:

- Auto swap when an external display connects / disconnects
- Quick switch between the built-in and external controller while docked (notification, Quick Settings tile, and Dock tab)
- Players 1–4 (P1 forwarded to the built-in pad; P2–P4 as stable virtual pads)
- Rumble is not forwarded to external controllers yet. The built-in pad has no force-feedback node; game rumble still uses Android’s vibrator path. See the [roadmap](docs/ROADMAP.md).
- Auto-Close: close the apps you add when you dock or undock, and open again only the one that was on screen, plus optional Retroid system extras
- Device data packs (permit lists and system extras live in JSON packs)

## What this is not

It does **not** fix the RP6 USB-C DisplayPort hotplug bug. If HDMI fails after undock, reboot with the dock attached (firmware issue).

## How this differs from upstream

This list compares this repository's `main` with upstream `main` at `17af306` (Docking Enhancer v0.1.4).

**Features**

- Swaps pads when an external display connects or disconnects. The mode can also be switched by hand from the notification, a Quick Settings tile, and the Dock tab.
- Controllers 1–4 slots, with Players 2–4 created as virtual pads by the daemon (`multi_pad.c`). Upstream forwards one pad through a favorite or manual pick.
- Same-name pads are told apart by their stable IDs.
- A Map button on every controller, with SDL_GameControllerDB profiles and button fixes applied to all four players.
- Auto-Close closes the apps you add on dock and undock, and opens again only the one that was on screen. Retroid system extras are defined in versioned JSON device packs.
- A rail UI with a first-run setup wizard (a device check, then Options with Add to Quick Settings, then Gestures, then Controllers), a Controllers tab, and a Help manual. Upstream has a main screen, a settings screen and a controller setup screen.
- Bluetooth recovery: when an assigned pad drops while docked, the app can bounce the adapter, at most three times per boot.

**Safety and recovery**

- Two ways out: Turn Off on the Dock tab stops forwarding and undoes every system change without closing any app, and Reset Everything in Settings does the same, then erases settings. Recovery steps are in [docs/RECOVERY.md](docs/RECOVERY.md).
- After a crash or an app update, the app reconciles: the supervisor restarts on `MY_PACKAGE_REPLACED`, extras left applied are restored on the next start, and an interrupted Bluetooth bounce turns the adapter back on.
- Every privileged call has a time limit, and a watchdog posts a notification when the supervisor stalls. Upstream's daemon has an owner watchdog, but the app side has neither.
- Hidden-node durability: the hidden-state file is written atomically with a version header. Corrupt or newer files are kept aside, not removed. Restores apply the recorded owner, mode and SELinux label, and a node that did not settle stays in the heal set.

**Correctness**

- A privileged read writes, reads back and removes its staging file under one lock. Staging files are per-app and swept. Upstream releases the lock between the transact and the read.
- Commands over PServer's limit of about 250 bytes run from a script. Upstream sends them as they are, and PServer drops them without an error.
- A daemon launch waits for this app's own daemon to start, not for any `input_mirror`.

**Versioning**

- The app and daemon handshake on protocol version and capabilities through a shared `:protocol` module ([docs/PROTOCOL.md](docs/PROTOCOL.md)). A daemon that does not match is relaunched once, then forwarding stops.
- Settings carry a schema version, and settings written by a newer version are never overwritten. Packs must declare a version and are checked against JSON Schemas. The hidden-state and extras baselines files have version headers.

**Testing and CI**

- CI workflows, where upstream has none: unit tests, Lint, Spotless/ktlint, native daemon tests, 60-second libFuzzer runs on the config and FIFO parsers, clang-tidy, CodeQL, a secrets scan, a release build, Detekt, a Kover coverage floor per module, and a non-blocking pane screenshot check.
- A daemon reproducibility check rebuilds `input_mirror` with the Linux NDK and compares it with the committed binary.
- `scripts/device-check.sh` runs on-device checks that never dock or touch Bluetooth. Manual checks are listed in [docs/DEVICE_TESTING.md](docs/DEVICE_TESTING.md).

**Release integrity**

- Releases are built and signed in GitHub Actions from a tag. The keystore is read through an AWS OIDC role.
- The signer is checked against the published certificate SHA-256 below, and the build gets a provenance attestation.
- Version codes come from the tag and only increase. See [docs/RELEASING.md](docs/RELEASING.md).

## Requirements

- Retroid Pocket 6 (Android 13) with stock `PServerBinder` (no Magisk or `su` needed; the firmware service runs commands as root). Checked firmware builds are in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)
- External display (USB-C hub / dock + HDMI)
- Bluetooth or USB gamepads

## Bluetooth reconnect (important)

While docked and playing with your controller (not the Retroid's buttons), if a Controllers-assigned pad that was connected earlier in this dock session drops and stays gone for 12 seconds, and **no** assigned pad, or pad being played, is still connected over Bluetooth, the app may bounce the Bluetooth adapter (`cmd bluetooth_manager disable` / `enable` via PServer). Only Bluetooth connections count: a wired or other non-Bluetooth controller that is still connected does not prevent a bounce. Each drop causes at most one bounce: a pad you switch off is not tried again until it has connected again. A pad that never connected this session does not cause one. When every slot is empty, a leftover pre-setup pick can still be allowlisted until you assign slots. A bounce briefly drops **every** Bluetooth device on the handheld (headphones, other pads, etc.). At most three bounces per boot, at least 45 seconds apart. The app keeps checking until the adapter is back on, including after a restart if it was stopped in between. Turn off the master switch, or play with the Retroid's buttons, to disable this.

## What runs as root (PServer)

Through Retroid’s `PServerBinder` the app can:

- Start and stop the native controller-forwarding daemon (`input_mirror`)
- Run `input_mirror --keeper` while dock extras are applied, so an uninstall or Clear storage still puts those values back
- Run `input_mirror --heal` when forwarding is off, to restore `/dev/input` nodes a crashed daemon left hidden
- Read `/proc/bus/input/devices` and `dumpsys input`, to tell which node is which controller
- Run `getprop ro.build.display.id` and `getenforce` for the diagnostics report
- Run allowlisted pack hooks: `setprop`, `getprop`, `settings put` / `settings get` / `settings delete`, `am force-stop`, and app launches (`get` / `delete` capture and restore values on undock). Force-stop and launch only reach apps you added in Auto-Close, which offers user-installed apps with a launcher icon. System apps, the home screen and this app are never offered. An added app is launched again only if it was on screen when it was closed (read with `dumpsys activity activities`)
- Bounce the Bluetooth adapter as described above

The app writes the daemon’s config file and control fifo itself. Those writes do not go through PServer.

The daemon runs as root and hides or restores the `/dev/input` nodes it forwards. It writes controller events into the built-in pad’s node, and creates virtual `uinput` devices: Dock Pad 2–4, a mouse, and a touchscreen named "Wireless Controller Touchpad" that serves the mouse. It also runs a few fixed commands of its own, not from pack JSON: `input keyevent 4` (Home as Back and the Select+L1 hold), `cmd statusbar expand-notifications` / `collapse` (virtual-mouse shade), and the commands behind the Select+R1 hold, which closes the foreground app: `dumpsys activity` / `dumpsys window` to see which app it is, `cmd package resolve-activity` to look up the default home app, `cmd activity stack remove` to drop the app from recents, and `am force-stop`. Your default home app, this app, SystemUI, and launchers are skipped.

Nothing else is sent as free-form shell from pack JSON.

## Install

1. Download the APK from [Releases](../../releases).
2. Install and open it. Allow the Bluetooth (Nearby devices) prompt, which lets the app reconnect a dropped controller.
3. Run **Setup** from Dock (or complete the first-launch wizard): assign Controller 1–4. Assigned Controllers 2–4 are the only extras used. If Controller 1 is empty, the first connected pad that is not reserved for Controllers 2–4 becomes Player 1. Clearing every slot returns to using any connected pad.
4. Dock + HDMI; assigned pads take their slots. Optionally add apps to close on dock and undock on the Auto-Close tab; the one on screen is reopened.

## Development

```bash
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="$HOME/Library/Android/sdk"

# App
./android/gradlew -p android :app:assembleDebug
adb install -r ./android/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.jessemull.rp6dockdoctor.debug/com.odininputmirror.MainActivity

# Native daemon (only when android/app/src/main/native/*.c changes)
./scripts/build-input-mirror.sh
./scripts/check-input-mirror-sync.sh
```

Pack authoring: [docs/PACKS.md](docs/PACKS.md). Internals: [docs/TECHNICAL.md](docs/TECHNICAL.md). App ↔ daemon protocol: [docs/PROTOCOL.md](docs/PROTOCOL.md). Compatibility: [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md). Releasing: [docs/RELEASING.md](docs/RELEASING.md). Research on a Shizuku / adb-shell mode: [docs/SHIZUKU.md](docs/SHIZUKU.md). Changes: [CHANGELOG.md](CHANGELOG.md).

Release: push a `v*` tag. GitHub Actions assumes the AWS OIDC role in repository variable `AWS_ROLE_ARN`, reads the keystore from Secrets Manager (see [docs/RELEASING.md](docs/RELEASING.md)), then checks the signer against `ANDROID_CERT_SHA256` (colon-separated or bare hex). Published cert SHA-256: `A7:AC:98:C9:3F:DF:3E:96:70:33:97:51:98:9E:4D:50:66:9F:86:D9:A9:3D:C4:D6:53:B6:0A:B8:04:94:54:14`. Pull requests run [.github/workflows/ci.yml](.github/workflows/ci.yml).

## Contributing

Use **JDK 17**, the **Android SDK** (platform `android-37.1`), and **adb**. Install NDK **`28.2.13676358`** only when you change `android/app/src/main/native/` (see [docs/TECHNICAL.md](docs/TECHNICAL.md)). **Docker** runs the native daemon tests the same way CI does.

| Platform | Typical paths |
|---|---|
| macOS | `export JAVA_HOME="$(/usr/libexec/java_home -v 17)"` and `export ANDROID_HOME="$HOME/Library/Android/sdk"` |
| Linux | `JAVA_HOME` to your JDK 17 install; `ANDROID_HOME` often `$HOME/Android/Sdk` |
| Windows | JDK 17 in `JAVA_HOME`; SDK under `%LOCALAPPDATA%\Android\Sdk`; use `.\android\gradlew.bat` and `.\scripts\build-input-mirror.ps1` |

Full build, test, and device-check steps: [CONTRIBUTING.md](CONTRIBUTING.md). Recovery on the handheld: [docs/RECOVERY.md](docs/RECOVERY.md). Security reports: [SECURITY.md](SECURITY.md). Community standards: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

**`-PforceDock` (debug only).** The debug build reads the Gradle property `forceDock`. Pass `-PforceDock=true` to assemble a debug APK that always behaves as docked (`BuildConfig.FORCE_DOCK_MODE_FOR_DEV`), so you can exercise forwarding on a handheld with no HDMI attached. Default is `false`; release builds ignore it.

```bash
./android/gradlew -p android :app:assembleDebug -PforceDock=true
```

On device, after a debug install, `scripts/device-check.sh all` runs automated checks that do not dock or touch Bluetooth (see [CONTRIBUTING.md](CONTRIBUTING.md)).

## License

[GNU General Public License v2.0](LICENSE). Upstream and the PServer technique are attributed in [NOTICE.md](NOTICE.md). SDL_GameControllerDB, Inter and the Gamepad Asset Pack controller drawings are attributed in [third-party/gamecontrollerdb/NOTICE.md](third-party/gamecontrollerdb/NOTICE.md), [third-party/inter/NOTICE.md](third-party/inter/NOTICE.md) and [third-party/gamepad-asset-pack/NOTICE.md](third-party/gamepad-asset-pack/NOTICE.md).
