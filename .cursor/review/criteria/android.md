# Android components and platform (AND)

**Review kinds:** pr, repo
**Applies when:** any file under `android/app/src/main/`, any manifest or Gradle build file, or any Android API use in `:data` is in scope.
**Policy:** `docs/TECHNICAL.md`. **References:** OWASP MASVS 2.1 (MASVS-PLATFORM, MASVS-CODE), Android app security best practices.

## How to review

Read `AndroidManifest.xml` in full, and `:data`'s debug manifest, on every review that touches `:app`. For each component, ask who can reach it and with what input. For each new API call, check the minimum SDK (28) and the target SDK (35) behavior.

```bash
rg -n "exported|intent-filter|permission|foregroundServiceType" android/app/src/main/AndroidManifest.xml
rg -n "PendingIntent\.|registerReceiver|getParcelableExtra|getStringExtra|Build\.VERSION" android --glob '!**/test/**'
```

## Criteria

- **AND-01** (MUST) Exported components stay minimal: the launcher activity, the tile service behind `BIND_QUICK_SETTINGS_TILE`, the boot receiver, and in debug builds only `DeviceCheckReceiver` behind `android.permission.DUMP` (`android/data/src/debug/AndroidManifest.xml`). A new exported component or intent filter is protected by a permission or validates every input. Verify: the manifest diff.
- **AND-02** (MUST) Intents from outside the app are validated: actions are checked (the boot receiver ignores anything but `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`), and extras are treated as untrusted. Verify: read each `onReceive`, `onStartCommand`, and `onCreate` that reads an intent.
- **AND-03** (MUST) PendingIntents are explicit and `FLAG_IMMUTABLE` on API 23+. Verify: the second search.
- **AND-04** (MUST) Every permission is justified; runtime permissions (`POST_NOTIFICATIONS`, `BLUETOOTH_CONNECT`) are requested before use, and the code works or degrades visibly when they are denied. Verify: the manifest diff and each permission's call sites.
- **AND-05** (MUST) The foreground service keeps a declared `specialUse` type, shows its notification promptly, and is started only from contexts Android 13–15 allow, including after boot. Verify: read the service start paths.
- **AND-06** (SHOULD) Nothing blocking runs on the main thread: no binder transacts, root calls, file I/O, or sleeps in `onReceive`, `onCreate`, or composition. Verify: trace each new call's dispatcher.
- **AND-07** (MUST) The diagnostics `FileProvider` stays unexported, its paths in `res/xml/diagnostics_paths.xml` stay minimal, and access is granted per URI. Verify: read both files.
- **AND-08** (SHOULD) Lifecycle is respected: coroutine scopes are cancelled in `onDestroy` or tied to `viewModelScope`, receivers and callbacks are unregistered, and no Activity context outlives its Activity. Verify: read each new scope, receiver, and callback.
- **AND-09** (SHOULD) Calls newer than API 28 are guarded with `Build.VERSION` checks, and target-SDK behavior changes are handled. Verify: the API level of each new call.
- **AND-10** (SHOULD) Release-only behavior holds: any new reflection on app classes, or reflectively parsed class, comes with an R8 keep rule in a new `proguard-rules.pro` (today the only reflection is on the platform's `android.os.ServiceManager`, which needs none), and `allowBackup="false"` is preserved. Verify: search for `Class.forName`, `getDeclaredMethod` and serialization libraries, the manifest, and GATE-11 when it applies.

## Automatic-fail signals

- A new exported component with no permission and no input validation.
- A mutable or implicit PendingIntent.
- Root or binder work on the main thread.
