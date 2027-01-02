# Bluetooth (BT)

**Review kinds:** pr, repo
**Applies when:** any Bluetooth code (`BondedGamepadReconnecter`, adapter or profile use, the `known_bt_pads` preferences) or anything that triggers it is in scope, and on every repo review.
**Policy:** `docs/TECHNICAL.md`.

## How to review

On this firmware, apps cannot call HID `connect()` (it needs `BLUETOOTH_PRIVILEGED`) and neither can the root shell, so reconnection works by turning the adapter off and on through PServer. That bounce disconnects every Bluetooth device, so every condition that can trigger it matters.

```bash
rg -n "BluetoothAdapter|BluetoothDevice|getProfileProxy|bluetooth_manager|BLUETOOTH_CONNECT" android --glob '!**/test/**'
```

## Criteria

- **BT-01** (MUST) Only allowlisted pads (MACs from configured `stableId`s and `known_bt_pads`) are ever considered; devices the user did not configure are never acted on, except that a connected controller's battery level is read whether it is in a slot or not. Verify: trace the allowlist from `remember()` to the bounce decision.
- **BT-02** (MUST) The adapter bounce stays rate-limited (`MIN_INTERVAL_MS`, `MAX_BOUNCES_PER_BOOT`) and only fires when docked, Bluetooth Reconnect is on, permission is granted, the shell is available, the adapter is on, the HID proxy is ready, no allowlisted pad is connected or connecting, and at least one that was connected earlier in this dock session has dropped (`BluetoothBouncePolicy.shouldBounce`). Verify: read every guard; a loosened bound needs a stated reason.
- **BT-03** (MUST) The bounce's side effect (every Bluetooth device drops for a few seconds) is documented for users, and the documented ways to stop it (the master switch, the Bluetooth Reconnect switch, and choosing Retroid's buttons) are honored. Verify: the README and the settings path.
- **BT-04** (MUST) `BLUETOOTH_CONNECT` is checked before adapter or device calls, and `SecurityException` is handled. Verify: read each call.
- **BT-05** (SHOULD) Full MAC addresses are not written to logs, and the diagnostics report masks them (`DiagnosticsReport.maskAddresses`). Verify: read new `AppLog` lines and the report path.
- **BT-06** (SHOULD) Profile proxies are closed and callbacks are not leaked across supervisor restarts. Verify: read each `getProfileProxy` and `closeProfileProxy`.
- **BT-07** (SHOULD) No code depends on privileged or hidden Bluetooth APIs, or on reflection into Bluetooth internals, without on-device evidence that it works on the RP6. Verify: the PR body or device evidence.

## Automatic-fail signals

- A path that can bounce Bluetooth without the rate limit, or for a device the user did not configure.
- A full MAC address in a log or the diagnostics report.
