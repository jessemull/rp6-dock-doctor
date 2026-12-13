# Authoring packs

Packs live under `android/app/src/main/assets/packs/` and are loaded at runtime. Business logic discovers installed apps and connected pads; it does not hard-code emulator or controller lists.

## Layout

```
packs/
  hooks/actions.json          # allowlisted action types
  devices/rp6.json            # device permit list + system extras + dock/undock hooks
  emulators/*.json            # one file per emulator
```

## Adding an emulator

1. Copy an existing file under `emulators/`.
2. Set `packageName` to the Play/sideload package.
3. Set `dockHooks` / `undockHooks` (usually `forceStop` + optional `launch`).
4. Optionally set `playerSetupWriter` (`dolphin_gcpad` today) and `configPaths`.
5. Rebuild/install — Settings lists the pack only when the package is installed.

## Adding a device (e.g. RP5)

1. Copy `devices/rp6.json` → `devices/rp5.json`.
2. Fill vendor/product and permitted `setprop` / `settings` keys.
3. Point `PackLoader.loadDevicePack("rp5")` (or auto-select from model) when wiring RP5.

## Allowed hook actions

Only types listed in `hooks/actions.json` run. `setprop` / `settings` keys must appear on the device pack permit list. There is no free-form shell from JSON.
