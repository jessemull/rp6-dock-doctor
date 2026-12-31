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


def tap(label, wait=2, index=-1, packages=FRONT):
    ui.tap(label, wait=wait, index=index, packages=packages)


def installed():
    return f"package:{REL}" in device.sh("pm list packages").split()


def values():
    return {key: device.setting("system", key) for key in ("accelerometer_rotation", "user_rotation")}


def shows(report, name, text, seconds=15):
    report.check(name, ui.wait_for(text, seconds), str(ui.texts()[:14]))


def run(report, apk):
    state.write_prefs(master_enabled=False)
    pad, dummy = pads.Pad("E2E Release Pad"), pads.Pad("E2E First")
    device.put_setting("system", "accelerometer_rotation", "1")
    done = device.adb("install", str(apk), timeout=180)
    report.check("the release APK installs", "Success" in done, done)
    device.sh(f"am start -n {ACTIVITY}")
    time.sleep(6)
    if device.front() in PROMPTS:
        tap("ALLOW", packages=PROMPTS)
    shows(report, "first start shows Setup", "This Device Is Ready")
    tap("Get Started")
    tap("Next")
    tap("Next")
    dummy.on(3)
    pad.on(5)
    tap("Choose a controller…", index=0)
    tap(pad.name, wait=3)
    tap("Not Now")
    tap("Done", wait=4)
    shows(report, "Setup finishes on the Dock tab", "Ready to Dock")
    tv.dock(10)
    shows(report, "docking starts playing", "Playing With Your Controller", 30)
    with pads.Listener() as listener:
        events = listener.during(lambda: pad.press("north"), 1)
    report.check("the controller plays as the built-in one",
                 any(n == device.BUILT_IN and c == pads.BUTTONS["north"] and v == 1 for n, k, c, v in events),
                 str(events[:6]))
    tv.undock(8)
    tap("Extras", index=0)
    tap("Lock to Landscape")
    tap("Use Extras", wait=4)
    before = values()
    tv.dock(10)
    report.check("docking applies the chosen extra", values()["accelerometer_rotation"] == "0", str(values()))
    tv.undock(9)
    report.check("undocking puts it back",
                 values()["accelerometer_rotation"] == before["accelerometer_rotation"], str(values()))
    tv.dock(10)
    device.adb("uninstall", REL, timeout=120)
    time.sleep(20)
    report.check("uninstalling while docked removes forwarding", not device.daemons(), str(device.daemons()))
    report.check("uninstalling while docked puts the extra back",
                 values()["accelerometer_rotation"] == "1", str(values()))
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
