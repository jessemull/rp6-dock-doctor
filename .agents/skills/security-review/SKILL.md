---
name: security-review
description: >-
  Security pass for RP6 Dock Doctor: root and PServer commands, /dev/input
  permissions, the C daemon, secrets and release signing, exported components,
  Bluetooth side effects, logging privacy, workflows, and AWS. Use when
  reviewing security-sensitive changes or running a security pass.
---

# Security Review

Read `.agents/review/REVIEW.md` and, in full: `.agents/review/criteria/root.md`, `native.md`, `security.md`, `android.md`, `bluetooth.md`, `ci-cd.md`, `infrastructure.md`, `dependencies.md`.

The criteria files are the checklist; this skill adds the searches. A search is a heuristic, so read every in-scope file as well. Inside a `pr-review` or `repo-review`, record results in the ledger's criterion rows; on its own, report findings in the `REPORT_TEMPLATE.md` finding format with `path:line`, severity, and confidence.

New trust boundaries (network access, a new exported component, a new root capability, a new AWS resource) are for the owner to decide; report them, do not approve them.

---

## Root and PServer

The first search lists the root call sites. The second lists interpolations in every file that has a
call site or builds a command string for one; add any new builder to it.

```bash
rg -n "\.exec\(|\.read\(|\.readFirstLine\(|launchDaemon\(|executeAsRoot\(|transact\(|PrivilegedHookShell|PServer" android --glob '!**/test/**'
rg -n '\$' android/data/src/main/java --glob '*Shell*.kt' --glob 'RootMirrorProcessRepository.kt' --glob 'InputMirrorConstants.kt' --glob 'ExtrasKeeper.kt' --glob 'BondedGamepadReconnecter.kt' --glob 'AndroidInputDeviceRepository.kt' --glob 'DiagnosticsReport.kt'
rg -n "chmod|chown|mknod|setxattr|setprop|settings put|pm |am " android scripts --glob '!**/test/**'
```

- [ ] Every value interpolated into a root command goes through `shellQuote` or is a compile-time constant
- [ ] Only binaries under `filesDir` are executed, after the hash check
- [ ] No node or file is given wider permissions than it had; restored nodes keep their original mode
- [ ] Every path the daemon changes is validated (evdev major 13 for `/dev/input`)
- [ ] Root output is treated as untrusted: `MirrorShell.readFirstLine` carries only the reply's first line, `read` returns the full multi-line output, and each parser handles what it can get

## The C daemon

```bash
rg -n "strcpy|strcat|sprintf\(|gets\(|atoi|system\(|popen" android/app/src/main/native
rg -n "Wl,-z|fstack-protector|FORTIFY|fPIE|-pie" scripts/build-input-mirror.*
```

- [ ] No unbounded copies; every buffer and array index is bounded
- [ ] Numbers from the command line, config, or fifo are range-checked
- [ ] Hardening flags are identical in the `.sh` and `.ps1` builds

## Secrets and signing

```bash
git ls-files | rg -n '\.(jks|keystore|p12|pfx|pem|key)$|keystore\.properties|(^|/)\.env'
rg -n "signingConfig|storePassword|keyPassword|keystore" android --glob '*.gradle'
```

- [ ] The `secrets` gate is clean
- [ ] No signing material tracked; `.gitignore` patterns intact
- [ ] Release signing never falls back to a debug key; the release job checks the certificate fingerprint

## App surface and privacy

```bash
rg -n "exported|permission" android/app/src/main/AndroidManifest.xml
rg -n "android.permission.INTERNET|java\.net\.|HttpURLConnection" android
rg -n "Log\.|AppLog\." android --glob '!**/test/**' | rg -i "address|mac|serial"
```

- [ ] No new exported component without a permission or input validation
- [ ] No network access
- [ ] No unmasked MAC address or serial in logs or the diagnostics report

## Workflows and AWS

```bash
rg -n "uses:|permissions:|pull_request_target|secrets\.|\$\{\{\s*github\.event" .github
```

- [ ] Actions pinned by SHA; least-privilege tokens; no secrets on pull-request jobs
- [ ] The release role trusts only this repository's `release` environment and can only read the keystore secret
