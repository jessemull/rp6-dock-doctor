# Authoring packs

Packs live under `android/app/src/main/assets/packs/` and are loaded at runtime. Emulator discovery
intersects pack `packageName` values with installed packages. Handheld identification today uses the
hard-coded `HANDHELD_PROFILES` table in Kotlin — device-pack `vendorId` / `builtInProductId` are
parsed and reserved for future wiring, but editing them does not change detection yet.

## Layout

```
packs/
  hooks/actions.json          # allowlisted action types
  devices/rp6.json            # permit lists + system extras + device dock/undock hooks
  emulators/*.json            # one file per emulator
```

## Schema

### `hooks/actions.json`

```json
{ "version": 1, "allowedActionTypes": ["notify", "mirror.start", "mirror.stop", "forceStop", "launch", "setprop", "settings"] }
```

Only types in `allowedActionTypes` may appear on hooks. There is no free-form shell from JSON.

### Hook action object

| Field | Used by | Notes |
|---|---|---|
| `type` | all | Required. Must be allowlisted. |
| `title`, `text` | `notify` | Notification title/body. |
| `package` | `forceStop`, `launch` | Package name, or `@package` / `@self` (resolves to the enclosing emulator pack's `packageName`). |
| `key`, `value` | `setprop` | Key must be on the device pack `permittedSetprops` list. |
| `namespace`, `key`, `value` | `settings` | Namespace+key must be on `permittedSettings`. |

### Device pack (`devices/*.json`)

| Field | Meaning |
|---|---|
| `id`, `displayName` | Pack identity. |
| `vendorId`, `builtInProductId` | Documented identifiers; **not** what drives handheld detection today. |
| `permittedSetprops` | Allowlist of `setprop` keys. |
| `permittedSettings` | Allowlist of `{ "namespace", "key" }` for `settings put/get`. |
| `systemExtras[]` | Optional toggles: `id`, `label`, `description`, `dockActions[]`. On undock, previous values are restored when captured. `undockActions[]` supplies **restore sentinels** (fallback `setprop` / `settings put` values when the pre-dock read was empty, unset, or failed); undock restore writes captured baselines only and does **not** re-run `undockActions` as hooks. Keys listed only in `undockActions` still participate in baseline capture. |
| `dockHooks[]` / `undockHooks[]` | Device-level hooks run on pad-mode enter/exit (always, independent of emulator restart flags). |

A malformed device pack fails to load and disables pack hooks for that device id.

### Emulator pack (`emulators/*.json`)

| Field | Meaning |
|---|---|
| `id`, `displayName`, `packageName` | Identity; the Emulators tab lists the pack only when `packageName` is installed (subject to Android package visibility). |
| `platforms` | Optional subtitle on the Emulators tab. Blank or missing values display as `Multi-system`. |
| `restartOnDock` / `restartOnUndock` | **Required gating.** Defaults to `false`. Emulator `dockHooks` / `undockHooks` run only when the matching flag is true **and** the user enabled that package under Emulators. |
| `dockHooks[]` / `undockHooks[]` | Usually `forceStop` with `"package": "@package"`. |

## Adding an emulator

1. Copy an existing file under `emulators/`.
2. Set `packageName` to the Play/sideload package.
3. Set `restartOnDock` / `restartOnUndock` to `true` if hooks should run.
4. Set `dockHooks` / `undockHooks` (usually `forceStop` with `"package": "@package"`).
5. Rebuild/install — the Emulators tab lists the pack only when the package is installed and visible to the app.

## Adding a device (e.g. RP5)

1. Copy `devices/rp6.json` → `devices/rp5.json`.
2. Fill permit lists (`permittedSetprops` / `permittedSettings`) and any system extras.
3. Add a matching entry to `HANDHELD_PROFILES` (detection is hard-coded until packs drive it).
4. Point `PackLoader.loadDevicePack("rp5")` (or auto-select from model) when wiring RP5.
