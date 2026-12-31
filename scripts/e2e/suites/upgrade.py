"""Updating from the last release candidate while docked keeps the settings and replaces the daemon.

v0.2.0-rc4 uses the release app's id in its debug build, so this needs two APKs:
  .out/apk/rc4-debug.apk           built from the tag
  .out/apk/current-release-id.apk  a current debug build with applicationIdSuffix set to ""
Both are uninstalled afterwards. The release app must not be installed beforehand.
"""

import time

import device
import ids
import pads
import state
import tv
import ui
from suites.edge_cases import alive, playing, stop

ORDER = 210
BY_NAME = True

OLD = state.OUT / "apk/rc4-debug.apk"
NEW = state.OUT / "apk/current-release-id.apk"


def binary():
    """The checksum of the program the running daemon was started from."""
    return device.privileged("for p in $(pidof input_mirror); do sha256sum < /proc/$p/exe; done").split()[:1]


def update(report, release):
    pad, dummy = pads.Pad("E2E Upgrade Pad"), pads.Pad("E2E First")
    # The older version's settings: no version stamp and its own names for two choices.
    old = {
        "setup_completed": True, "master_enabled": True, "auto_mirror_enabled": True,
        "home_as_back": False, "combo_hold_kill_app": False, "virtual_mouse": True,
        "favorite_external_id": pad.id, "favorite_external_name": pad.name,
        "rumble_enabled": True,
    }
    done = device.adb("install", str(OLD), timeout=180)
    if not report.check("the older version installs", "Success" in done, done):
        return
    for name in state.PERMISSIONS:
        device.sh(f"pm grant {release} {name}")
    state.open_app()
    wanted = state.prefs_xml(old).encode()
    state.replace_data(
        lambda: device.adb("exec-in", f"run-as {release} sh -c 'cat > shared_prefs/input_mirror.xml'",
                           stdin=wanted, binary=True), wanted)
    state.open_app()
    tv.dock()
    dummy.on(3)
    pad.on(20)
    before, old_binary = device.daemons(), binary()
    report.check("old version forwards before the update", bool(before), str(before))
    done = device.adb("install", "-r", str(NEW), timeout=180)
    if not report.check("the update installs over it", "Success" in done, done):
        return
    time.sleep(40)
    playing(report, "after updating while docked", pad)
    after = device.daemons()
    report.check("the update replaces the running daemon",
                 len(after) == 1 and after != before and binary() != old_binary,
                 f"{before} {old_binary} then {after} {binary()}")
    report.check("settings were moved to the new format", state.saved("schema_version") == "3",
                 str(state.saved("schema_version")))
    report.check("the controller stays assigned to Player 1",
                 (state.saved("controller_slot_ids") or "").split("\n")[0] == pad.id,
                 str(state.saved("controller_slot_ids")))
    report.check("the other choices are kept",
                 state.saved("virtual_mouse") == "true" and state.saved("home_as_back") == "false"
                 and state.saved("dock_controller") == "External",
                 f"{state.saved('virtual_mouse')} {state.saved('dock_controller')}")
    command = device.privileged("for p in $(pidof input_mirror); do tr '\\0' ' ' < /proc/$p/cmdline; done")
    report.check("Back starts on and Select + R1 stays off", "--select-l1-back" in command
                 and "--select-r1-home" not in command, command)
    state.open_app()
    report.check("Setup does not come back after the update", not ui.has_id(ids.WIZARD_NEXT), str(ui.texts()[:8]))
    alive(report, "after the update")


def run(report):
    if not OLD.exists() or not NEW.exists():
        report.skip("upgrade", f"needs {OLD.name} and {NEW.name} in {OLD.parent}")
        return
    debug, activity = device.PKG, device.ACTIVITY
    release = debug.removesuffix(".debug")
    if f"package:{release}" in device.sh("pm list packages").split():
        report.skip("upgrade", f"{release} is already installed; its data would be lost")
        return
    state.write_prefs(master_enabled=False)
    device.PKG, device.ACTIVITY = release, f"{release}/com.odininputmirror.MainActivity"
    try:
        update(report, release)
    finally:
        stop()
        device.adb("uninstall", release, timeout=120)
        device.PKG, device.ACTIVITY = debug, activity
