"""An hour docked with a controller in use: forwarding stays up and the logs stay small."""

import re
import time

import device
import pads
from suites.edge_cases import alive, playing, start, stop

ORDER = 200
SECONDS = 4200
BY_NAME = True

MINUTES = 60


def sizes():
    found = device.run_as("cd files; stat -c '%s %n' logs/* input_mirror.log* 2>/dev/null")
    return {line.split()[1]: int(line.split()[0]) for line in found.splitlines() if line}


def memory():
    """The app's memory in MB."""
    found = re.search(r"TOTAL PSS:\s+(\d+)", device.sh(f"dumpsys meminfo {device.PKG}"))
    return int(found[1]) / 1024 if found else 0


def run(report):
    pad = pads.Pad("E2E Soak Pad")
    start([pad])
    playing(report, "start of the hour", pad)
    first, before, held = device.daemons(), sizes(), memory()
    for minute in range(1, MINUTES + 1):
        pad.press("north", wait=0)
        time.sleep(58)
        if minute % 10 == 0:
            print(f"   {minute} min: daemon {device.daemons()}, logs {sum(sizes().values())} bytes", flush=True)
    playing(report, "end of the hour", pad)
    report.check("the same forwarding process all hour", device.daemons() == first, f"{first} then {device.daemons()}")
    after = sizes()
    report.check("logs stay under 2 MB", sum(after.values()) < 2_000_000, f"{before} then {after}")
    now = memory()
    report.check("memory does not grow by more than 20 MB", 0 < now < held + 20, f"{held:.0f} then {now:.0f} MB")
    alive(report, "after an hour")
    stop()
