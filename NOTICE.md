# Notices and attributions

RP6 Dock Doctor
Copyright (C) 2026 Jesse Mull and contributors

This program is free software, distributed under the terms of the GNU General
Public License v2.0. See [LICENSE](LICENSE) for the full text.

## Upstream

This project is a hard fork of **Docking Enhancer (Odin Input Mirror)**
by Ezequiel-CE (https://github.com/Ezequiel-CE/Docking-Enhancer), licensed
under the GNU General Public License v2.0.

Docking Enhancer (Odin Input Mirror)
Copyright (C) 2026 Ezequiel-CE

## Third-party techniques and code

### No-root PServer technique

The no-root approach used by this project — obtaining the stock firmware's
`PServerBinder` service via reflection and running privileged commands through
it — was pioneered by **ClusterTune**
(https://github.com/AurelioB/ClusterTune) and popularized by **PULSE**
(https://github.com/keiretrogaming/pulse), which is licensed under the GNU
General Public License v2.0.

The PServerBinder access code in
`android/data/src/main/java/com/odininputmirror/data/PServerExec.kt` is adapted
from PULSE's `RootExec.kt`. This project is licensed under the GPL v2.0 in part
because it incorporates that work.

Please keep this attribution intact in any fork or redistribution; the GPL
requires it.

## Bundled third-party assets

The app shows [third-party/licenses.txt](third-party/licenses.txt) under Settings → Licenses.

SDL_GameControllerDB, Inter and the Gamepad Asset Pack have their own notices:

- [third-party/gamecontrollerdb/NOTICE.md](third-party/gamecontrollerdb/NOTICE.md)
- [third-party/inter/NOTICE.md](third-party/inter/NOTICE.md)
- [third-party/gamepad-asset-pack/NOTICE.md](third-party/gamepad-asset-pack/NOTICE.md)
