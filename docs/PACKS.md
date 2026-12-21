# Authoring packs

Packs live under `android/app/src/main/assets/packs/` and are loaded at runtime. Emulator discovery
intersects pack `packageName` values with installed packages. The device pack is chosen by
model: the first pack whose `models` list names `Build.MODEL` (case and surrounding spaces ignored).
Handheld identification itself (which input node is the built-in pad) is still the `HANDHELD_PROFILES`
table in Kotlin, not packs.

Every pack has a JSON Schema under [`docs/schemas/`](schemas/). CI validates the shipped packs with a
pinned validator (`scripts/validate-packs.sh`, ajv-cli 5.0.0 via npx); run it locally before committing a
pack change.

## Layout

```
packs/
  hooks/actions.json          # allowlisted action types
  devices/rp6.json            # models + permit lists + system extras + device dock/undock hooks
  emulators/*.json            # one file per emulator
```

## Schema

### `hooks/actions.json`

```json
{ "version": 1, "allowedActionTypes": ["notify", "mirror.stop", "forceStop", "launch", "setprop", "settings"] }
```

Only types in `allowedActionTypes` may appear on hooks. There is no free-form shell from JSON. There is no
`mirror.start`: forwarding starts only from the supervisor's own decision, never from a hook.

### Version

Every pack file carries `"version": 1`. A pack with no version or any other version is rejected whole:
the app does not guess at a format it does not know. Rejections are never silent — each one is logged,
added to the hook event log, and posted once per process as a "Some packs were not loaded"
notification. A malformed entry (a hook without a `type`, a blank string in a list, a blank settings
permit) rejects its pack rather than being dropped from it.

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
| `version` | Required, `1`. |
| `models` | Required, non-empty. `Build.MODEL` values this pack applies to, e.g. `"Retroid Pocket 6"`. |
| `permittedSetprops` | Allowlist of `setprop` keys. |
| `permittedSettings` | Allowlist of `{ "namespace", "key" }` for `settings put/get`. |
| `systemExtras[]` | Optional toggles: `id`, `label`, `description`, `dockActions[]`, `advanced` (`true` lists the toggle under Settings > Advanced instead of the Extras tab), and `requiresPresentProp` (a property from `permittedSetprops`; when it is unset on this firmware the toggle is hidden and never applied). On undock, previous values are restored when captured. `undockActions[]` supplies **restore sentinels** (fallback `setprop` / `settings put` values when the pre-dock read was empty, unset, or failed); undock restore writes captured baselines only and does **not** re-run `undockActions` as hooks. Keys listed only in `undockActions` still participate in baseline capture. |
| `dockHooks[]` / `undockHooks[]` | Device-level hooks run on pad-mode enter/exit (always, independent of emulator restart flags). |

A rejected device pack, or no pack naming this model, turns device hooks and system extras off (and is
reported as above).

### Emulator pack (`emulators/*.json`)

| Field | Meaning |
|---|---|
| `version` | Required, `1`. |
| `id`, `displayName`, `packageName` | Identity; the Auto-Close tab lists the pack as a suggestion when `packageName` is installed and has a launcher icon. Apps without a pack are listed under Other Apps with a generated pack that only closes them. |
| `packageNames` | Use instead of `packageName` when one emulator ships under several IDs (for example a Play Store build and a GitHub build). Each installed ID gets its own row. |
| `platforms` | Optional subtitle on the Auto-Close tab. Blank or missing values display as `Multi-system`. |
| `restartOnDock` / `restartOnUndock` | **Required gating.** Defaults to `false`. Emulator `dockHooks` / `undockHooks` run only when the matching flag is true **and** the user enabled that package on the Auto-Close tab. |
| `dockHooks[]` / `undockHooks[]` | Usually `forceStop` with `"package": "@package"`. |

## Adding an emulator

1. Copy an existing file under `emulators/`.
2. Set `packageName` to the Play/sideload package, or `packageNames` when the emulator ships under more than one ID. Check the real ID on a device with `adb shell pm list packages`.
3. Add every package ID to `<queries>` in `android/app/src/main/AndroidManifest.xml`. The launcher-intent query already makes launchable apps visible; the explicit entry keeps the pack's app visible either way, and `PackJsonTest` fails when an ID is missing.
4. Set `restartOnDock` / `restartOnUndock` to `true` if hooks should run.
5. Set `dockHooks` / `undockHooks` (usually `forceStop` with `"package": "@package"`).
6. Run `./scripts/validate-packs.sh`, then rebuild/install — the Auto-Close tab lists the pack only when the package is installed and visible to the app.

## Adding a device (e.g. RP5)

1. Copy `devices/rp6.json` → `devices/rp5.json`.
2. Set `id` (e.g. `rp5`), and set `models` to the handheld's `Build.MODEL` (`adb shell getprop ro.product.model`).
3. Fill permit lists (`permittedSetprops` / `permittedSettings`) and any system extras.
4. Add a matching entry to `HANDHELD_PROFILES` if the built-in pad is not already detected.
5. Run `./scripts/validate-packs.sh`.
