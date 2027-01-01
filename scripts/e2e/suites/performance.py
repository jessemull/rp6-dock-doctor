"""What the app costs the handheld while nobody is looking at it, and how long forwarding takes.

Root commands are counted from the app's own "pserver" trace sections, so the installed build has to
have them. Processor time is what Android charged each process, as a share of one core. The debug build
runs slower than a release, so its processor time is an upper limit; the command counts are the same.
"""

import re
import statistics
import threading
import time

import device
import pads
import state
from suites.edge_cases import start, stop

ORDER = 210
BY_NAME = True

WATCH_S = 25
PRESSES = 40
CLOCK_TICKS = 100

# What a docked minute runs today: two list reads, each two commands, every 2.5 s. An unchanged
# session needs none, so lower this with the code and never raise it.
DOCKED_COMMANDS_PER_MINUTE = 100
# Leaving the app lists the controllers twice more, out of sight. Should be none.
LEAVING_COMMANDS = 8
LEAVING_S = 15
FORWARD_MS = 1.0


def cpu():
    """Processor time so far, in clock ticks: the app, root commands run for anyone, forwarding."""
    def fields(pid):
        stat = device.sh(f"cat /proc/{pid}/stat 2>/dev/null")
        return [int(n) for n in stat.rsplit(")", 1)[1].split()[11:15]] if ")" in stat else [0] * 4
    app, service, daemon = (fields(device.pid(name)) for name in (device.PKG, "pservice", "input_mirror"))
    # A root command is a child of the service, so its time is counted when it ends.
    return {"app": sum(app[:2]), "root commands": sum(service), "forwarding": sum(daemon[:2])}


def root_commands(seconds):
    trace = device.sh(f"atrace -b 8192 -t {seconds} -a {device.PKG}", timeout=seconds + 30)
    return len(re.findall(r"B\|\d+\|pserver\b", trace))


def background(label):
    """Root commands per minute, over a quiet stretch."""
    before, began = cpu(), time.time()
    commands = root_commands(WATCH_S) * 60 / WATCH_S
    after, took = cpu(), time.time() - began
    shares = {name: 100 * (after[name] - before[name]) / CLOCK_TICKS / took for name in after}
    print(f"   {label}: {commands:.0f} root commands a minute; of one core: "
          + ", ".join(f"{name} {share:.2f}%" for name, share in shares.items()), flush=True)
    return commands


def forwarding(pad):
    """Milliseconds from each wake of the forwarding process to it finishing and sleeping again."""
    found = []
    reader = threading.Thread(target=lambda: found.append(
        device.sh("atrace -b 32768 -t 12 sched", timeout=60)))
    reader.start()
    time.sleep(2)
    for _ in range(PRESSES):
        pad.press("north", hold=0.08, wait=0.08)
    reader.join()
    woken, times = None, []
    for line in found[0].splitlines():
        at = re.search(r" (\d+\.\d+): (sched_\w+): (.*)", line)
        if not at:
            continue
        if at[2] == "sched_waking" and "comm=input_mirror" in at[3]:
            woken = woken or float(at[1])
        elif at[2] == "sched_switch" and woken and re.search(r"prev_comm=input_mirror .*prev_state=[SD]", at[3]):
            times.append((float(at[1]) - woken) * 1000)
            woken = None
    return sorted(times)


def run(report):
    state.launch()
    device.sh("input keyevent HOME")
    leaving = root_commands(LEAVING_S)
    report.check("leaving the app stays within today's count", leaving <= LEAVING_COMMANDS, str(leaving))
    commands = background("undocked, app in the background")
    report.check("undocked: no root commands", commands == 0, f"{commands:.0f} a minute")

    pad = pads.Pad("E2E Speed Pad")
    start([pad])
    report.check("forwarding runs", device.wait_for_decision("Running", 25), device.decision())
    device.sh("input keyevent HOME")
    time.sleep(8)
    commands = background("docked, one controller, nothing changing")
    # None at all would mean that the build is not traced, not that it is free.
    report.check("docked: root commands stay within today's count",
                 0 < commands <= DOCKED_COMMANDS_PER_MINUTE, f"{commands:.0f} a minute")

    times = forwarding(pad)
    if report.check("every press was timed", len(times) >= PRESSES, f"{len(times)} wakes"):
        slowest = times[int(len(times) * 0.95)]
        print(f"   forwarding: {statistics.median(times):.3f} ms in the middle, "
              f"{slowest:.3f} ms at the 95th percentile, {len(times)} wakes", flush=True)
        report.check(f"forwarding takes under {FORWARD_MS} ms", slowest < FORWARD_MS, f"{slowest:.3f} ms")
    stop()
