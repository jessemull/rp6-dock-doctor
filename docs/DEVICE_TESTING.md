# Device testing

## Automated

With a debug build installed on the handheld:

```bash
scripts/device-check.sh all
```

Every line should say PASS. These checks do not dock, touch Bluetooth, or need a controller.

## Manual

Run these in one session before a release. Each needs hands on the device, a dock, or a
controller, so the script cannot do them.

| # | Check | Steps | Expected |
|---|---|---|---|
| M1 | Dock, one pad | Dock with one Bluetooth pad connected. Play, then undock. | Forwarding starts and Player 1 works. After undock the built-in controls work. |
| M2 | Players 2-4 | Dock with two to four pads. | Each pad gets the slot shown in Controllers. |
| M3 | Force stop during restore | Undock, then at once Settings > Apps > RP6 Dock Doctor > Force stop. Reopen the app. | Built-in controls work and no input device stays hidden. |
| M4 | Log growth | Stay docked and forwarding for about an hour. | `input_mirror.log` stays under about 1 MiB. |
| M5 | `gamepad_takeover` | Docked, turn the extra that sets it on, then off. | Note whether the pad behaves differently. Decides whether the extra stays. |
| M6 | Bluetooth re-enable | Docked with a pad that drops, let the app bounce Bluetooth, and force stop it mid-bounce. Reopen. | Bluetooth comes back on by itself. |
| M7 | Reset while docked | Docked, Settings > Reset. | Forwarding stays off until you turn it on. |
