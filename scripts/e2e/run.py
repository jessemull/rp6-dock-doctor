#!/usr/bin/env python3
"""End-to-end tests on a connected handheld, with a simulated TV and virtual controllers.

    python3 scripts/e2e/run.py list           the suites
    python3 scripts/e2e/run.py all            every suite
    python3 scripts/e2e/run.py <suite> ...    some suites
    python3 scripts/e2e/run.py restore        put the handheld back after an interrupted run

The handheld must be undocked, on its charger, with every real controller off. The debug build
must be installed. Nothing here reboots it.
"""

import importlib
import pkgutil
import re
import signal
import sys
import traceback

import device
import pads
import state
import suites
import tv
from report import Report

SUITE_SECONDS = 1500


def names():
    modules = [module.name for module in pkgutil.iter_modules(suites.__path__)]
    return sorted(modules, key=lambda name: importlib.import_module(f"suites.{name}").ORDER)


def preflight():
    if not state.installed():
        raise SystemExit(f"{device.PKG} is not installed.")
    if device.setting("global", "overlay_display_devices") not in ("", "null"):
        raise SystemExit("A simulated display is already set. Run restore, or turn it off.")
    for block in device.sh("cat /proc/bus/input/devices").split("\n\n"):
        name = re.search(r'N: Name="(.*)"', block)
        # USB and Bluetooth buses.
        if name and re.search(r"Bus=000[35] ", block) and not name[1].startswith("Retroid"):
            raise SystemExit(f"Turn off the real controller first: {name[1]}")


def alarm(*_):
    raise TimeoutError("the suite ran out of time")


def main(arguments):
    if not arguments or arguments[0] == "list":
        print(__doc__)
        print("Suites:", ", ".join(names()))
        return 0
    if arguments[0] == "restore":
        state.restore()
        return 0
    # "all" leaves out the suites that only run when named, such as the hour-long one.
    chosen = [n for n in names() if not getattr(importlib.import_module(f"suites.{n}"), "BY_NAME", False)] if arguments == ["all"] else arguments
    unknown = [name for name in chosen if name not in names()]
    if unknown:
        raise SystemExit(f"Unknown suite: {', '.join(unknown)}")
    preflight()
    state.snapshot()
    report = Report()
    signal.signal(signal.SIGALRM, alarm)
    try:
        device.put_setting("global", "stay_on_while_plugged_in", "7")
        for name in chosen:
            report.suite = name
            print(f"== {name}", flush=True)
            try:
                module = importlib.import_module(f"suites.{name}")
                signal.alarm(getattr(module, "SECONDS", SUITE_SECONDS))
                state.reset()
                module.run(report)
            except device.Lost:
                raise
            except Exception as error:
                report.check("suite ran to the end", False, repr(error))
                traceback.print_exc(limit=3)
            finally:
                signal.alarm(0)
                pads.all_off()
                pads.Pad.allowed = staticmethod(lambda: True)
                tv.undock(3)
    except device.Lost as error:
        report.check("handheld stayed connected", False, str(error))
    finally:
        try:
            state.restore()
        except device.Lost:
            print("Lost the handheld. Reconnect, then: python3 scripts/e2e/run.py restore")
        report.summary()
    return 1 if report.failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
