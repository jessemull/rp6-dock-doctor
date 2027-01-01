#!/usr/bin/env python3
"""How fast the app opens and changes tabs, as a release build, and the root commands that costs.

    python3 scripts/e2e/app_speed.py            builds the app, then measures it
    python3 scripts/e2e/app_speed.py app.apk    measures that APK

Building needs ANDROID_HOME. The build is the release one plus tracing, and its own app
(com.jessemull.rp6dockdoctor.benchmark), so the others and their data are left alone. It is removed
afterwards. The handheld must be undocked and nobody using it.

Macrobenchmark cannot do this: it needs Perfetto, which records nothing on the RP6's firmware.
"""

import os
import pathlib
import re
import statistics
import subprocess
import sys
import threading
import time

import device
import ids
import tv
import ui

APP = "com.jessemull.rp6dockdoctor.benchmark"
ACTIVITY = f"{APP}/com.odininputmirror.MainActivity"
ANDROID = pathlib.Path(__file__).resolve().parents[2] / "android"
BUILT = ANDROID / "app/build/outputs/apk/benchmark/app-benchmark.apk"
TABS = ["Gestures", "Controllers", "Extras", "Emulators", "Settings", "Help", "Dock"]
ROUNDS = 5


def during(action, seconds):
    """Runs [action] and returns (start, length in ms) of each root command over [seconds]."""
    found = []
    reader = threading.Thread(target=lambda: found.append(
        device.sh(f"atrace -b 8192 -t {seconds} -a {APP}", timeout=seconds + 30)))
    reader.start()
    time.sleep(1)
    action()
    reader.join()
    # Sections nest within a thread, so each end closes the latest begin.
    stacks, commands = {}, []
    for line in found[0].splitlines():
        mark = re.search(r"-(\d+)\s+\(.*?\).*? (\d+\.\d+): tracing_mark_write: ([BE])\|\d+(?:\|(.*))?", line)
        if not mark:
            continue
        stack = stacks.setdefault(mark[1], [])
        if mark[3] == "B":
            stack.append((mark[4], float(mark[2])))
        elif stack:
            name, began = stack.pop()
            if name == "pserver":
                commands.append((began, (float(mark[2]) - began) * 1000))
    return commands


def finish_setup():
    for permission in ("BLUETOOTH_CONNECT", "POST_NOTIFICATIONS"):
        device.sh(f"pm grant {APP} android.permission.{permission}")
    device.sh(f"am start -W -n {ACTIVITY}")
    if ui.wait_for_id(ids.WIZARD_LEAVE):
        ui.tap_id(ids.WIZARD_LEAVE, packages=(APP,))
        ui.tap_id(ids.DIALOG_CONFIRM, packages=(APP,))
    if not ui.wait_for_id(ids.rail("Dock")):
        raise SystemExit("Setup did not close.")


def opening():
    def start():
        times.append(int(re.search(r"TotalTime: (\d+)", device.sh(f"am start -W -n {ACTIVITY}"))[1]))

    times, counts, waits = [], [], []
    for _ in range(ROUNDS):
        device.sh("input keyevent HOME")
        device.sh(f"am force-stop {APP}")
        time.sleep(1)
        commands = during(start, 6)
        counts.append(len(commands))
        waits.append(sum(length for _, length in commands))
    print(f"open: {statistics.median(times):.0f} ms to the first frame {times}")
    print(f"open: {statistics.median(counts):.0f} root commands {counts}, "
          f"taking {statistics.median(waits):.0f} ms in all {[round(wait) for wait in waits]}", flush=True)
    if not any(counts):
        raise SystemExit("No root command was traced, so the counts mean nothing.")


def changing_tabs():
    places = {node.id: node.centre for node in ui.nodes() if node.id.startswith("rail:")}
    for name in ("first visit", "again"):
        device.sh(f"dumpsys gfxinfo {APP} reset")

        def visit():
            for tab in TABS:
                ui.tap_at(*places[ids.rail(tab)], wait=0.7, packages=(APP,))

        commands = during(visit, 12)
        stats = device.sh(f"dumpsys gfxinfo {APP}")

        def stat(label):
            return re.search(rf"{label}: (\S+)", stats)[1]

        print(f"tabs, {name}: {stat('Total frames rendered')} frames, {stat('Janky frames')} late, "
              f"{stat('50th percentile')} in the middle, {stat('95th percentile')} at the 95th percentile, "
              f"{stat('99th percentile')} at the 99th; {len(commands)} root commands", flush=True)


def main(arguments):
    if len(arguments) > 1 or (arguments and arguments[0].startswith("-")):
        raise SystemExit(__doc__)
    if f"package:{APP}" in device.sh("pm list packages").split():
        raise SystemExit(f"{APP} is already installed. Uninstall it first.")
    if device.setting("global", "overlay_display_devices") not in ("", "null"):
        raise SystemExit("A simulated display is set.")
    if not arguments:
        if "ANDROID_HOME" not in os.environ:
            raise SystemExit("Set ANDROID_HOME.")
        subprocess.run(["./gradlew", "-Pbenchmark", ":app:assembleBenchmark"], cwd=ANDROID, check=True)
    apk = arguments[0] if arguments else BUILT
    try:
        done = device.adb("install", str(apk), timeout=180)
        if "Success" not in done:
            raise SystemExit(f"The APK did not install: {done}")
        tv.wake(1)
        finish_setup()
        opening()
        changing_tabs()
    finally:
        device.adb("uninstall", APP, timeout=120)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
