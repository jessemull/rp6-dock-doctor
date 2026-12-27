# Secrets, privacy, and trust boundaries (SEC)

**Review kinds:** pr, repo
**Applies when:** always, for every file type including docs, tests, scripts, and workflows.
**Procedure:** the `security-review` skill. **References:** OWASP MASVS 2.1, OWASP Mobile Top 10 2024 (M2 supply chain, M4 input validation, M8 misconfiguration), OWASP Top 10:2025.

Root and shell injection are in [root.md](root.md), workflow security in [ci-cd.md](ci-cd.md), AWS in [infrastructure.md](infrastructure.md).

## How to review

The trust boundaries are: other apps on the device (exported components, files, PServer itself), the root shell, pack JSON and third-party data shipped as assets, the user's Bluetooth devices, GitHub Actions, and the AWS secret that holds the signing key. For each changed line, ask whether untrusted data reaches a sink (shell, path, log, root operation) and whether secret or personal data can reach a log, an artifact, or the repo.

```bash
git ls-files | rg -n '\.(jks|keystore|p12|pfx|pem|key)$|keystore\.properties|(^|/)\.env'
rg -n "android.permission.INTERNET|HttpURLConnection|OkHttp|java\.net\.(URL|Socket)" android
```

## Criteria

- **SEC-01** (MUST) No secrets anywhere in the tree or history: keystores, passwords, AWS keys, tokens. Verify: the `secrets` gate plus reading every changed file.
- **SEC-02** (MUST) No signing material is tracked and the secret patterns in `.gitignore` are intact. Verify: the first search and the `.gitignore` diff.
- **SEC-03** (MUST) The app keeps no network access: no `INTERNET` permission and no network code. Adding either is a new trust boundary that needs an explicit decision from the owner. Verify: the second search.
- **SEC-04** (MUST) Logs and the diagnostics report contain no unmasked MAC addresses, no serial numbers, and no content from other apps. Verify: read new log and report lines.
- **SEC-05** (MUST) Scripts quote their variables and do not build commands from input. Verify: read changed `.sh` and `.ps1` files.
- **SEC-06** (MUST) No path traversal: every file the app or daemon reads or writes is under `filesDir` or a validated system path. Verify: trace each path to its inputs.
- **SEC-07** (SHOULD) Third-party data shipped in the APK (`gamecontrollerdb.txt`, PromptFont, Inter, the Gamepad Asset Pack drawings) comes from the documented source, with its license and notice under `third-party/` and in `third-party/licenses.txt`, the text the app shows. Verify: the refresh scripts and the notices.
- **SEC-08** (MUST) A new trust boundary (exported component, root capability, permission, network, third-party service, AWS resource) is called out in the PR for the owner's decision. Verify: compare the diff with this list.
- **SEC-09** (SHOULD) Security-relevant changes come with a regression test or a recorded device check. Verify: the tests and the PR body.
- **SEC-10** (MUST) Release signing stays isolated: only the release job, behind the `release` environment, can read the key; `build.gradle` never falls back to a debug key; the published certificate fingerprint is `A7:AC:98:C9:3F:DF:3E:96:70:33:97:51:98:9E:4D:50:66:9F:86:D9:A9:3D:C4:D6:53:B6:0A:B8:04:94:54:14`. Verify: `build.gradle` signing config and the release workflow.

## Automatic-fail signals

- A secret or signing material anywhere in the tree.
- Network access added without the owner's decision.
- An unmasked MAC address in a log or report.
