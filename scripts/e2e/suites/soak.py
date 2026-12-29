"""An hour docked with a controller in use: forwarding stays up and the logs stay small."""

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


def run(report):
    pad = pads.Pad("E2E Soak Pad")
    start([pad])
    playing(report, "start of the hour", pad)
    first, before = device.daemons(), sizes()
    for minute in range(1, MINUTES + 1):
        pad.press("north", wait=0)
        time.sleep(58)
        if minute % 10 == 0:
            print(f"   {minute} min: daemon {device.daemons()}, logs {sum(sizes().values())} bytes", flush=True)
    playing(report, "end of the hour", pad)
    report.check("the same forwarding process all hour", device.daemons() == first, f"{first} then {device.daemons()}")
    after = sizes()
    report.check("logs stay under 2 MB", sum(after.values()) < 2_000_000, f"{before} then {after}")
    alive(report, "after an hour")
    stop()
