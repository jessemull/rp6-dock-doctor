#!/usr/bin/env python3
"""A short pass over a signed release APK: install, Setup, dock, play, extras, undock, uninstall.

    python3 scripts/e2e/release_smoke.py               builds the release APK, then tests it
    python3 scripts/e2e/release_smoke.py release.apk   tests that APK

Building needs ANDROID_HOME. Without android/keystore.properties the build is signed with the
Android debug key, which proves the minified app but not the release signature.

A release build's data cannot be read, so this goes by screen text, system settings and input
events. The release app is uninstalled afterwards; it must not be installed beforehand. The debug
build stays installed, switched off for the duration, and is put back at the end.
"""

import os
import pathlib
import re
import subprocess
import sys
import time
import traceback

import device
import ids
import pads
import state
import tv
import ui
from report import Report

REL = device.PKG.removesuffix(".debug")
ACTIVITY = f"{REL}/com.odininputmirror.MainActivity"
FRONT = (REL,)
PROMPTS = ("com.android.permissioncontroller", "com.google.android.permissioncontroller")
ANDROID = pathlib.Path(__file__).resolve().parents[2] / "android"
BUILT = ANDROID / "app/build/outputs/apk/release"


def build():
    """Builds the release APK and returns its path, signing it with the debug key if need be."""
    signs = (ANDROID / "keystore.properties").exists()
    # Looked for first, so a missing one does not waste the build.
    tools = sorted(pathlib.Path(os.environ.get("ANDROID_HOME", ""), "build-tools").glob("*/apksigner"),
                   key=lambda tool: [int(n) for n in re.findall(r"\d+", tool.parent.name)])
    if not signs and ("ANDROID_HOME" not in os.environ or not tools):
        raise SystemExit("Set ANDROID_HOME to an Android SDK with build-tools.")
    subprocess.run(["./gradlew", ":app:assembleRelease"], cwd=ANDROID, check=True)
    if signs:
        return BUILT / "app-release.apk"
    signed = BUILT / "app-release-debug-signed.apk"
    print("No keystore.properties: signing with the Android debug key.", flush=True)
    subprocess.run([str(tools[-1]), "sign", "--ks", str(pathlib.Path.home() / ".android/debug.keystore"),
                    "--ks-pass", "pass:android", "--out", str(signed),
                    str(BUILT / "app-release-unsigned.apk")], check=True)
    return signed


def tap(id, wait=2):
    ui.tap_id(id, wait=wait, packages=FRONT)


def installed():
    return f"package:{REL}" in device.sh("pm list packages").split()


def values():
    found = {key: device.setting("system", key) for key in ("accelerometer_rotation", "performance_mode", "fan_mode")}
    found["zen_mode"] = device.setting("global", "zen_mode")
    return found


def switch(id):
    for _ in range(5):
        if ui.has_id(id):
            break
        device.sh("input swipe 1100 900 1100 250 250")
        time.sleep(1.4)
    tap(id)


def shows(report, name, id, seconds=15):
    report.check(name, ui.wait_for_id(id, seconds), str(ui.texts()[:14]))


def run(report, apk):
    state.write_prefs(master_enabled=False)
    pad, dummy = pads.Pad("E2E Release Pad"), pads.Pad("E2E First")
    # Sport, which the firmware never picks by itself when performance changes.
    state.put_settings([["system", "accelerometer_rotation", "1"], ["global", "zen_mode", "0"],
                        ["system", "performance_mode", "0"], ["system", "fan_mode", "5"]])
    done = device.adb("install", str(apk), timeout=180)
    report.check("the release APK installs", "Success" in done, done)
    device.sh(f"am start -n {ACTIVITY}")
    time.sleep(6)
    if device.front() in PROMPTS:
        ui.tap("ALLOW", wait=2, packages=PROMPTS)
    shows(report, "first start shows Setup", ids.WIZARD_DEVICE + "Available")
    for _ in range(3):
        tap(ids.WIZARD_NEXT)
    dummy.on(3)
    pad.on(5)
    tap(ids.slot(1, "select"))
    ui.tap(pad.name, wait=3, packages=FRONT)
    tap(ids.DIALOG_CANCEL)
    tap(ids.WIZARD_DONE, wait=4)
    shows(report, "Setup finishes on the Dock tab", ids.headline("dock_overall_ready"))
    tv.dock(10)
    shows(report, "docking starts playing", ids.headline("dock_overall_playing"), 30)
    with pads.Listener() as listener:
        events = listener.during(lambda: pad.press("north"), 1)
    report.check("the controller plays as the built-in one",
                 any(n == device.BUILT_IN and c == pads.BUTTONS["north"] and v == 1 for n, k, c, v in events),
                 str(events[:6]))
    tv.undock(8)
    tap(ids.rail("Extras"))
    before = values()
    tap(ids.USE_EXTRAS)
    tap(ids.extra("tv_landscape"))
    switch(ids.extra("performance"))
    tap(ids.extra_option("performance", "high"))
    switch(ids.extra("do_not_disturb"))
    docked = {"accelerometer_rotation": "0", "performance_mode": "2", "fan_mode": "5", "zen_mode": "1"}
    tv.dock(12)
    report.check("docking applies the chosen extras", values() == docked, str(values()))
    tv.undock(12)
    report.check("undocking puts them back", values() == before, str(values()))
    tv.dock(12)
    report.check("a second dock applies them again", values() == docked, str(values()))
    device.adb("uninstall", REL, timeout=120)
    time.sleep(20)
    report.check("uninstalling while docked removes forwarding", not device.daemons(), str(device.daemons()))
    report.check("uninstalling while docked puts the extras back", values() == before, str(values()))
    report.check("uninstalling leaves no extra controllers", not device.outputs(), str(device.outputs()))


def main(arguments):
    if len(arguments) > 1 or (arguments and arguments[0].startswith("-")):
        raise SystemExit(__doc__)
    if installed():
        raise SystemExit(f"{REL} is already installed; this would remove its data.")
    apk = arguments[0] if arguments else build()
    state.snapshot()
    report = Report()
    report.suite = "release"
    try:
        device.put_setting("global", "stay_on_while_plugged_in", "7")
        tv.wake(1)
        run(report, apk)
    except Exception as error:
        report.check("release smoke ran to the end", False, repr(error))
        traceback.print_exc(limit=3)
    finally:
        pads.all_off()
        tv.undock(3)
        if installed():
            device.adb("uninstall", REL, timeout=120)
        state.restore()
        report.summary()
    return 1 if report.failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
