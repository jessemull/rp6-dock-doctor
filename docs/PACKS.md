# Authoring packs

Packs live under `android/app/src/main/assets/packs/` and are loaded at runtime. The device pack is chosen by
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
| `titleKey`, `textKey` | `notify` | Notification title/body in the app's own words. `titleKey`: `product_name`. `textKey`: `display_connected`, `display_disconnected`. A new key needs a string resource, an entry in `PACK_WORDS` (`ProblemText.kt`) and in the schema. |
| `title`, `text` | `notify` | Literal title/body, used when there is no key or the build lacks it. A `notify` hook needs `title` or `titleKey`. |
| `package` | `forceStop`, `launch` | Package name; it must be an app the user added to Auto-Close. |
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
| `systemExtras[]` | Optional toggles: `id`, `label`, `description`, `dockActions[]`, `advanced` (`true` lists the toggle under Settings > Advanced instead of the Extras tab), and `requiresPresentProp` (a property from `permittedSetprops`; when it is unset on this firmware the toggle is hidden and never applied). On undock, previous values are restored when captured. `undockActions[]` supplies **restore sentinels** for when the value before docking is not known. A `setprop` uses one only when the read failed (an unset property is put back as `""`, as is a failed read with no sentinel). A `settings` key uses one when the read failed or the key had no value; with no sentinel the setting is deleted. Undock restore writes captured baselines only and does **not** re-run `undockActions` as hooks. Keys listed only in `undockActions` still participate in baseline capture. |
| `dockHooks[]` / `undockHooks[]` | Device-level hooks run on a real dock and undock. |

A rejected device pack, or no pack naming this model, turns device hooks and system extras off. A
rejection is reported as above; a model no pack names gets a "No dock extras for this model"
notification instead. Values already applied are still restored.

Auto-Close needs no pack: the user adds a non-system app with a launcher icon. System apps, the home screen, and this app are not offered.

## Adding a device (e.g. RP5)

1. Copy `devices/rp6.json` → `devices/rp5.json`.
2. Set `id` (e.g. `rp5`), and set `models` to the handheld's `Build.MODEL` (`adb shell getprop ro.product.model`).
3. Fill permit lists (`permittedSetprops` / `permittedSettings`) and any system extras.
4. Add a matching entry to `HANDHELD_PROFILES` if the built-in pad is not already detected.
5. Run `./scripts/validate-packs.sh`.
