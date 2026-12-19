# Changelog

Notable changes to RP6 Dock Doctor. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/). Release candidates (`vX.Y.Z-rcN`) are published as GitHub pre-releases and use the notes of the version they lead to.

Versions before 0.2.0 were released by upstream [Docking Enhancer](https://github.com/Ezequiel-CE/Docking-Enhancer).

## [Unreleased]

## [0.2.0] - Unreleased

First release of the RP6 Dock Doctor fork.

### Added

- Automatic swap to Bluetooth or USB pads when an external display connects, and back to the built-in pad when it disconnects.
- Manual TV-pad / Handheld toggle from the notification, a Quick Settings tile, and the Dock tab.
- Players 1–4: Player 1 is forwarded to the built-in pad, and Players 2–4 appear as stable virtual pads.
- Controllers tab and setup wizard for assigning pads to slots, with same-name pads kept distinct.
- Allowlisted emulator restart hooks and optional Retroid system extras, captured on dock and restored on undock.
- Device and emulator data packs in JSON.
- Restore stock in Settings: turns the app off and undoes every system change, with a report of each step. Reset runs it first.
- Recovery and Uninstall help, and [docs/RECOVERY.md](docs/RECOVERY.md).
- Recovery from interruptions: system extras left applied are restored on the next start, a stuck privileged command times out, Bluetooth comes back on after an interrupted bounce, and the supervisor restarts after an app update.

### Changed

- New application id, `com.jessemull.rp6dockdoctor`, so the app installs beside upstream Docking Enhancer.
- Version codes come from the release tag and only increase.

### Fixed

- Long privileged commands no longer fail silently. The root service ignores commands over about 250 bytes, so those now run from a script.
