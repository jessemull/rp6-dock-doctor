# SDL_GameControllerDB

Bundled at `android/data/src/main/assets/gamecontrollerdb.txt`, filtered to the `platform:Linux`
entries of the community database at
https://github.com/mdqinc/SDL_GameControllerDB — the daemon reads the pad's Linux event stream, so
those are the entries that describe what it sees. Android entries number their controls by Android's
own scheme and are left out. Refresh with `scripts/refresh-gamecontrollerdb.ps1`.

**Upstream revision:** commit `7593c5fe37f730b9a0dba7f60e1cb2d22ee6e4de` (2026-12-03). The refresh
script pins that SHA; bump both the script and this NOTICE together when refreshing.

Licensed under the zlib license (see [LICENSE.txt](LICENSE.txt)), copyright Sam Lantinga and the
database's community of contributors.

## What it is used for

The profile of a controller the user has not mapped themselves. It is looked up live on every mirror
start, matching the pad's SDL GUID the way SDL does (exact, then without CRC, then without version,
then vendor:product), and is never copied into the user's own settings.

## The index translation

Database values (`b3`, `a2`, `h0.4`) are SDL joystick indices, not evdev codes. SDL's Linux backend
assigns them by walking the device's declared capabilities in code order — buttons from
`BTN_JOYSTICK` (0x120) up and then from 0, axes in `ABS_*` order skipping the hat range, hats as
their own pair list. The `SdlJoystickIndex` object in
`android/domain/src/main/java/com/odininputmirror/domain/profile/SdlJoystickIndex.kt` reproduces that
walk over the pad's `/proc` capability bitmasks; refreshing the bundled file is just re-running the
filter, no re-translation involved.
