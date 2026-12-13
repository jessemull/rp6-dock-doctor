# On-device spikes (RP6 / firmware 406)

Captured over wireless ADB during Dock Pad Swap bring-up.

## Rumble path

- Built-in pad `/dev/input/event7` ("Retroid Pocket Controller") has **no** `EV_FF` bits; it is a virtual node.
- Android still marks the InputDevice with `VIBRATOR`. Game rumble on that device goes to the handheld motor via `vibrator_manager` (id 0, CAPABILITY amplitude/compose).
- Approach: daemon fifo `rumble SLOT STRONG WEAK DURATION_MS` sends `EV_FF` to the **grabbed real** BT pad fd. Settings "Test rumble" exercises this. Full game→motor interception remains best-effort (listen/poll vibrator state when available).

## Twin behavior

- RP6 profile: vendor `0x2022`, built-in product `0x3001`, twin product also `0x3001` → built-in told apart by **name** (shared-id rule in `HandheldProfiles`).
- Re-validate with a Switch pad connected: compare `/proc/bus/input/devices` for firmware-republished twin vs real BT node before relying on hide-node sets.

## Emulator P2–P4 bindings

| App | Package | Config |
|-----|---------|--------|
| Dolphin | `org.dolphinemu.dolphinemu` | `.../files/Config/GCPadNew.ini` — `[GCPadN] Device = Android/...` |
| RetroArch | `com.retroarch.aarch64` | `.../files/retroarch.cfg` + autoconfig by device name |
| DuckStation | `com.github.stenzek.duckstation` | `.../files/settings.ini` |
| ARMSX2 | `com.armsx2` | `.../files/PCSX2-Android.ini` |
| PPSSPP | `org.ppsspp.ppsspp` | pack notes force-stop; controls under app storage |

Virtual pads are named **Dock Pad 2/3/4** (vendor `0x2323`, products `0x0002`–`0x0004`). Dolphin writer patches GCPad devices; other emulators use force-stop hooks + one-time manual bind to those names.
