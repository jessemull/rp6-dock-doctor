# RP6 Dock Doctor

**Dock your Retroid Pocket 6, pick up a Bluetooth or USB controller, and play on the TV. Up to four players, with no emulator remapping for Player 1 and no Magisk.**

RP6 Dock Doctor is a free, open-source Android app that makes your controller act as the Retroid's built-in one while docked. It is a fork of [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer) (GPL-2.0), built for the Retroid Pocket 6.

**Status:** release candidate. The first stable version is v0.2.0. [Download](../../releases) · [Roadmap](docs/ROADMAP.md) · [Changelog](CHANGELOG.md)

## Features

**Playing on the TV**

- **Automatic swap.** Your controller takes over when you connect a TV, and the Retroid's own controls come back when you disconnect it.
- **No remapping for Player 1.** Games and emulators see the Retroid's built-in controller, so the controls you already set up keep working.
- **Up to four players.** Players 2–4 appear as Dock Pad 2, 3 and 4, which you set up once in each emulator.
- **Bluetooth and USB controllers.** Use either kind, or both together.
- **Join while playing.** Controllers 2–4 can turn on mid-game without interrupting the others.
- **Play without Controller 1.** Players 2–4 work when Controller 1 is off or the Retroid is Player 1.
- **No double input.** Your controller is hidden from other apps while it is in use, so a game does not see it twice.

**Choosing controllers**

- **A controller for each player.** Assign Controllers 1–4, or leave them empty to use whatever is connected.
- **Matching controllers told apart.** Two with the same name each get a short tag, and pressing a button lights up that controller's row.
- **Name your controllers.** Give each one your own name, shown everywhere in the app.
- **Know who joined.** While docked, a short message names each controller that connects, with its player, and each that disconnects.
- **Battery levels.** See the battery of Bluetooth controllers that report one, such as Xbox, and get a message when it runs low while docked. PlayStation and Nintendo controllers don't show one yet.
- **Play with the Retroid's own buttons.** One setting keeps the built-in controls in use whenever you dock.
- **Switch for one dock.** Change controllers from the notification or a Quick Settings tile, and the switch ends when you undock.

**Button mapping**

- **Automatic button profiles.** Known controllers are mapped from the SDL_GameControllerDB database.
- **Change any button.** Each controller keeps its own fixes, whichever player it is.
- **Press to Map.** Set up a controller by pressing each button as the app asks for it.
- **Live button test.** Press buttons and watch them light up on a drawing of the controller.
- **Home and Back on any button.** Map them on Controllers 1–4.

**Shortcuts on Controller 1**

- **Home as Back.** A quick press of Home goes back.
- **Select + L1.** Hold for one second to go back.
- **Select + R1.** Hold for one second to go to the home screen.
- **Virtual mouse.** Hold L3 + R3 to move a pointer with the left stick, scroll with the right stick and click with A.

**When you dock and undock**

- **Auto-Close.** Closes the apps you choose so they pick up the right controllers, then reopens the one that was on screen.
- **Fan and performance.** Use a different fan mode, fan speed or performance mode while docked.
- **Refresh rate.** Choose 60 or 120 Hz while docked.
- **Charge Separation.** Runs the Retroid from the dock's power instead of charging the battery.
- **Quieter and darker.** Turn off the stick lights, the Retroid's own vibration and notifications while docked.
- **Lock to Landscape.** Stops the screen from rotating while docked.
- **Gamepad takeover.** Turns on Retroid's own gamepad takeover setting while docked.
- **Changes right away.** Pick or change any of these except Auto-Close while docked, without docking again.
- **Everything put back.** Settings changed for the dock return to their earlier values when you undock.
- **Adjustable delays.** Set how long to wait after the TV connects or disconnects.

**Reliability**

- **Bluetooth Reconnect.** Can restart Bluetooth to bring back a controller that dropped while docked, but never while headphones or speakers are connected. You can turn it off.
- **Recovery.** Changes left behind by a crash, an app update or an uninstall are undone.
- **One switch to undo it all.** Turning the app off reverses every system change without closing an app.
- **Backup and restore.** Save your settings, controller names and button maps to a file, and load them after a reinstall.
- **Reset Everything.** Undoes every change, then erases the app's settings.

**Setup and help**

- **Guided setup.** Checks the device first, then walks through options, shortcuts and controllers.
- **Works by controller.** Use the app from the couch without the touchscreen.
- **Light and dark.** The app follows Android's light and dark setting.
- **Built-in manual.** Setup steps, common tasks and fixes are in the Help tab.
- **Clear status.** The Dock tab says what is connected, what is missing and what to do next.
- **Problem reports.** Share or save a report with Bluetooth addresses and your Auto-Close apps hidden.

**Trust**

- **No Magisk or `su`.** It uses a service in Retroid's stock firmware, and [what runs as root](#what-runs-as-root-pserver) is listed below.
- **No internet permission.** The app does not ask Android for internet access. Check for Updates opens the releases page in your browser.
- **Signed releases.** GitHub Actions builds each release from its tag and signs it, with a provenance attestation.

## Requirements

- Retroid Pocket 6 (Android 13) with stock `PServerBinder` (no Magisk or `su` needed; the firmware service runs commands as root). Checked firmware builds are in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md)
- External display (USB-C hub / dock + HDMI)
- One or more Bluetooth or USB controllers

## Install

1. Download the APK from [Releases](../../releases).
2. Install and open it. Allow the Bluetooth (Nearby devices) prompt, which lets the app reconnect a dropped controller and read controller batteries.
3. Run **Setup** from Dock (or complete the first-launch wizard): assign Controller 1–4. Assigned Controllers 2–4 are the only extras used. If Controller 1 is empty, the first connected pad that is not reserved for Controllers 2–4 becomes Player 1. Clearing every slot returns to using any connected pad.
4. Dock + HDMI; assigned pads take their slots. Optionally add apps to close on dock and undock on the Auto-Close tab; the one on screen is reopened.

## Coming next

These are planned and **not in the app yet**. The [roadmap](docs/ROADMAP.md) has the details and the order.

- **Rumble.** Feel game vibration on Controllers 1–4, with a strength setting and a test.
- **Custom shortcuts.** Choose the buttons on every controller, with new screenshot, recent apps, volume and media actions.
- **Extra buttons.** Give the remaining spare buttons, such as a third and fourth paddle, something to do.
- **Stick and button tuning.** Dead zones, stick curves, rapid fire and D-pad as stick.
- **Quick menu.** Change settings over a running game.
- **Per-game mappings.** Give one game its own button layout, after v0.2.0.
- **More devices.** Support the Retroid Pocket 5 and Retroid Pocket Nova, after v0.2.0.

Later, if people ask: SDL3 controller support, PlayStation touchpad as a mouse, gyro, TV resolution, macros, pressing L + R to become Player 1, pairing in the app, and translations.

## Questions and known limits

- **Do I need to root my Retroid?** No. It works on the stock firmware, through a service Retroid ships that runs commands as root.
- **Does it work on the Retroid Pocket 5 or Pocket Nova?** Neither has been tested. Both are on the roadmap.
- **Do I have to set up my emulators?** Not for Player 1, if they already use the Retroid's controls. For multiplayer, set Players 2–4 to Dock Pad 2–4 once in each emulator.
- **Does my controller rumble?** Not yet. Game rumble stays on the Retroid.
- **What if the TV stays black after I dock again?** Restart the Retroid with the dock attached. This is a USB-C display bug in the firmware, and the app does not fix it.
- **Will Auto-Close lose my progress?** It can. It force-stops the apps you chose, so save your game before you dock or undock.
- **How do I undo everything?** Turn the app off on the Dock tab. If the app won't open, follow [docs/RECOVERY.md](docs/RECOVERY.md).

## Bluetooth reconnect (important)

While docked and playing with your controller (not the Retroid's buttons), if a Controllers-assigned pad that was connected earlier in this dock session drops and stays gone for 12 seconds, and **no** controller, other input device, headphones or speakers are still connected over Bluetooth, the app may bounce the Bluetooth adapter (`cmd bluetooth_manager disable` / `enable` via PServer). Only Bluetooth connections count: a wired or other non-Bluetooth controller that is still connected does not prevent a bounce. Each drop causes at most one bounce: a pad you switch off is not tried again until it has connected again. A pad that never connected this session does not cause one. When every slot is empty, a leftover pre-setup pick can still be allowlisted until you assign slots. While Bluetooth audio is connected the app waits, so a dropped controller has to be turned on by hand; if it is still gone when the audio disconnects, the bounce can happen then. A bounce briefly drops **every** Bluetooth device on the handheld. At most three bounces per boot, at least 45 seconds apart. The app keeps checking until the adapter is back on, including after a restart if it was stopped in between. To disable this, turn off Bluetooth Reconnect under Settings > Advanced. Turning off the master switch or playing with the Retroid's buttons stops it too.

## What runs as root (PServer)

Through Retroid’s `PServerBinder` the app can:

- Start and stop the native controller-forwarding daemon (`input_mirror`)
- Run `input_mirror --keeper` while dock extras are applied, so an uninstall or Clear storage still puts those values back
- Run `input_mirror --heal` when forwarding is off, to restore `/dev/input` nodes a crashed daemon left hidden
- Read `/proc/bus/input/devices`, to tell which node is which controller
- List and read the backups in `Download/Rp6DockDoctor` when you choose Restore Backup. Android would show the app only the files it saved itself, so after a reinstall it would find none
- Run `getprop ro.build.display.id` and `getenforce` for the diagnostics report
- Run allowlisted pack hooks: `setprop`, `getprop`, `settings put` / `settings get` / `settings delete`, `cmd notification set_dnd` (Do Not Disturb), `am force-stop`, and app launches. Before changing a value, the app reads it, then puts it back (or deletes it, if it was unset) when you undock or turn that extra off. Force-stop and launch only reach apps you added in Auto-Close, which offers user-installed apps with a launcher icon. System apps, the home screen and this app are never offered. An added app is launched again only if it was on screen when it was closed (read with `dumpsys activity activities`)
- Bounce the Bluetooth adapter as described above

The app writes the daemon’s config file and control fifo itself. Those writes do not go through PServer.

The daemon runs as root and hides or restores the `/dev/input` nodes it forwards. It writes controller events into the built-in pad’s node, and creates virtual `uinput` devices: Dock Pad 2–4, a mouse, and a touchscreen named "Wireless Controller Touchpad" that serves the mouse. It also runs a few fixed commands of its own, not from pack JSON: `input keyevent 4` (Home as Back and the Select+L1 hold), `input keyevent 3` (the Select+R1 hold, which goes to the home screen), and `cmd statusbar expand-notifications` / `collapse` (virtual-mouse shade).

Nothing else is sent as free-form shell from pack JSON.

## How this differs from upstream

This list compares this repository's `main` with upstream `main` at `17af306` (Docking Enhancer v0.1.4). Upstream has since released v0.2.0 and v0.2.1, which add rumble, SDL3 controller support, a quick menu and extra-button mapping; those are not compared here.

**Features**

- Swaps pads when an external display connects or disconnects. The mode can also be switched by hand from the notification, a Quick Settings tile, and the Dock tab.
- Controllers 1–4 slots, with Players 2–4 created as virtual pads by the daemon (`multi_pad.c`). Upstream forwards one pad through a favorite or manual pick.
- Same-name pads are told apart by their stable IDs.
- Button mapping for every controller, with SDL_GameControllerDB profiles and button fixes applied to all four players. Any button can also press the Retroid's Home or Back, and its rear M1 and M2.
- Auto-Close closes the apps you add on dock and undock, and opens again only the one that was on screen. Retroid system extras are defined in versioned JSON device packs.
- A rail UI with a first-run setup wizard (a device check, then Options with Add to Quick Settings, then Gestures, then Controllers), a Controllers tab, and a Help manual. Upstream has a main screen, a settings screen and a controller setup screen.
- Bluetooth recovery: when an assigned pad drops while docked, the app can bounce the adapter, at most three times per boot. A setting turns this off.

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

Pack authoring: [docs/PACKS.md](docs/PACKS.md). Internals: [docs/TECHNICAL.md](docs/TECHNICAL.md). App ↔ daemon protocol: [docs/PROTOCOL.md](docs/PROTOCOL.md). Compatibility: [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md). Releasing: [docs/RELEASING.md](docs/RELEASING.md). Changes: [CHANGELOG.md](CHANGELOG.md).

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
