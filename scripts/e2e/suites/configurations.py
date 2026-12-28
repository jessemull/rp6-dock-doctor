"""Every pair of options together, each docked and undocked once.

Each run checks the status headline, which controller comes out where, the shortcuts, the dock
extras, Auto-Close and the notification, then that undocking puts everything back.
"""

import itertools
import random
import time

import device
import pads
import state
import tv
import ui

ORDER = 100
SECONDS = 4500

EMULATORS = ("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold")
MOUSE = "RP6 Dock Doctor Mouse"
NOTIFY = "android.permission.POST_NOTIFICATIONS"
BEFORE = {"accelerometer_rotation": "1", "user_rotation": "3", "screen_off_timeout": "600000"}

FACTORS = {
    "choice": ("External", "BuiltIn"),
    "master": (True, False),
    "use_extras": (True, False),
    "landscape": (True, False),
    "dim": (True, False),
    "auto_close": (True, False),
    "home": (True, False),
    "combo": (True, False),
    "mouse": (True, False),
    "count": (0, 1, 2, 4),
    "order": ("pads first", "dock first"),
    "rotate": ("1", "0"),
    "notify": (True, False),
}


def pairwise(seed=1):
    """A small set of runs in which every value of every option meets every other."""
    rng = random.Random(seed)
    names = list(FACTORS)
    missing = {
        ((a, x), (b, y))
        for a, b in itertools.combinations(names, 2)
        for x in FACTORS[a]
        for y in FACTORS[b]
    }
    runs = []
    while missing:
        def gain(run):
            return sum(1 for (a, x), (b, y) in missing if run[a] == x and run[b] == y)

        candidates = [{n: rng.choice(FACTORS[n]) for n in names} for _ in range(300)]
        best = max(candidates, key=gain)
        missing -= {((a, best[a]), (b, best[b])) for a, b in itertools.combinations(names, 2)}
        runs.append(best)
    return runs


def describe(run):
    on = [n for n in ("master", "use_extras", "landscape", "dim", "auto_close", "home", "combo",
                      "mouse", "notify") if run[n]]
    return (f"{run['choice']}, {run['count']} pads, {run['order']}, rotate={run['rotate']}, "
            f"on: {' '.join(on) or 'nothing'}")


def system_values():
    return {key: device.setting("system", key) for key in BEFORE}


def headline(run):
    if not run["master"]:
        return "RP6 Dock Doctor Is Off"
    if run["choice"] == "BuiltIn":
        return "Using Retroid" if run["count"] < 2 else None
    return "Waiting for Your Controller" if run["count"] == 0 else "Playing With Your Controller"


def players(run):
    """{seat: output name} for the seats that should be forwarded."""
    if not run["master"]:
        return {}
    names = {1: device.BUILT_IN, 2: "Dock Pad 2", 3: "Dock Pad 3", 4: "Dock Pad 4"}
    first = 1 if run["choice"] == "External" else 2
    return {seat: names[seat] for seat in range(first, run["count"] + 1)}


def reached(events, source, code):
    return {name for name, kind, got, value in events
            if kind == 1 and got == code and value == 1 and name != source}


def check_inputs(report, label, run, seats):
    wanted = players(run)
    ours = {device.BUILT_IN, "Dock Pad 2", "Dock Pad 3", "Dock Pad 4"}
    wrong = []
    with pads.Listener() as listener:
        for seat, pad in enumerate(seats, 1):
            got = reached(listener.during(lambda: pad.press("north"), 0.8), pad.name,
                          pads.BUTTONS["north"]) & ours
            expected = {wanted[seat]} if seat in wanted else set()
            if got != expected:
                wrong.append(f"seat {seat} came out as {sorted(got)}, wanted {sorted(expected)}")
    report.check(f"{label}: each controller comes out where it should", not wrong, "; ".join(wrong))


def check_shortcuts(report, label, run, pad):
    """Only for Player 1 while it is forwarded."""
    mouse = run["mouse"]
    for name in ("select", "r3"):
        pad.event(1, pads.BUTTONS[name], 1)
    time.sleep(1.2)
    for name in ("r3", "select"):
        pad.event(1, pads.BUTTONS[name], 0)
    time.sleep(2)
    shown = MOUSE in device.input_nodes().values()
    report.check(f"{label}: Virtual Mouse {'appears' if mouse else 'stays off'}", shown == mouse)
    if shown:
        for name in ("select", "r3"):
            pad.event(1, pads.BUTTONS[name], 1)
        time.sleep(1.2)
        for name in ("r3", "select"):
            pad.event(1, pads.BUTTONS[name], 0)
        time.sleep(2)
    with pads.Listener() as listener:
        got = reached(listener.during(lambda: pad.press("mode"), 1), pad.name, pads.BUTTONS["mode"])
    forwarded = device.BUILT_IN in got
    report.check(f"{label}: Home {'goes back' if run['home'] else 'is forwarded'}",
                 forwarded != run["home"], str(sorted(got)))


def one_run(report, number, run, target):
    label = f"#{number}"
    print(f"   {label} {describe(run)}", flush=True)
    device.sh(f"pm {'grant' if run['notify'] else 'revoke'} {device.PKG} {NOTIFY}")
    for key, value in dict(BEFORE, accelerometer_rotation=run["rotate"]).items():
        device.put_setting("system", key, value)
    seats = [pads.Pad(f"E2E Cfg {letter}") for letter in "ABCD"[: run["count"]]]
    dummy = pads.Pad("E2E First")
    extras = [name for name, on in (("tv_landscape", run["landscape"]),
                                    ("handheld_screen_dim", run["dim"])) if on]
    apps = [target] if target and run["auto_close"] else []
    state.write_prefs(
        seats, dock_controller=run["choice"], master_enabled=run["master"],
        system_extras_enabled=run["use_extras"], enabled_system_extra_ids=extras,
        auto_close_app_names=apps, hook_package_names=apps, home_as_back=run["home"],
        combo_hold_kill_app=run["combo"], virtual_mouse=run["mouse"],
    )
    if target:
        device.sh(f"monkey -p {target} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
        time.sleep(5)
    state.open_app()
    original = system_values()

    def connect():
        if seats:
            dummy.on(3)
            for pad in seats:
                pad.on(3)

    if run["order"] == "pads first":
        connect()
        tv.dock(10)
    else:
        tv.dock(8)
        connect()
    time.sleep(8 if seats else 6)
    state.open_app()

    expected = headline(run)
    if expected:
        report.check(f"{label}: Dock tab says {expected!r}", ui.wait_for(expected, 15), str(ui.texts()[:8]))
    now = system_values()
    active = run["master"] and run["use_extras"]
    locked = now["accelerometer_rotation"] == "0" and now["user_rotation"] == "1"
    report.check(f"{label}: landscape {'locked' if active and run['landscape'] else 'left alone'}",
                 locked == (active and run["landscape"]), f"{now}")
    dimmed = now["screen_off_timeout"] == "15000"
    report.check(f"{label}: screen timeout {'shortened' if active and run['dim'] else 'left alone'}",
                 dimmed == (active and run["dim"]), f"{now}")
    if target:
        closed = not device.pid(target)
        wanted = bool(apps) and run["master"]
        report.check(f"{label}: Auto-Close app {'closed' if wanted else 'left running'}", closed == wanted)
    posted = f"pkg={device.PKG} " in device.sh("dumpsys notification --noredact | grep NotificationRecord")
    report.check(f"{label}: notification {'shown' if run['notify'] else 'absent'}",
                 posted == run["notify"] or (run["notify"] and not run["master"]), f"posted={posted}")
    check_inputs(report, label, run, seats)
    if seats and 1 in players(run):
        check_shortcuts(report, label, run, seats[0])

    pads.all_off()
    tv.undock(9)
    now = system_values()
    # The rotation the screen is at moves by itself while auto-rotate is on.
    wrong = {k: now[k] for k in now if now[k] != original[k]
             and not (k == "user_rotation" and original["accelerometer_rotation"] == "1")}
    report.check(f"{label}: undocking puts the settings back", not wrong, f"{wrong}, before {original}")
    report.check(f"{label}: undocking leaves no forwarding", not device.daemons() and not device.outputs(),
                 f"{device.daemons()} {device.outputs()}")
    if target:
        device.sh(f"am force-stop {target}")


def run(report):
    installed = device.sh("pm list packages")
    target = next((name for name in EMULATORS if f"package:{name}\n" in installed), None)
    if target and device.pid(target):
        target = None
    if not target:
        report.skip("Auto-Close in combinations", "needs PPSSPP installed and not running")
    runs = pairwise()
    print(f"   {len(runs)} runs", flush=True)
    for number, one in enumerate(runs, 1):
        try:
            one_run(report, number, one, target)
        except device.Lost:
            raise
        except Exception as error:
            report.check(f"#{number} ran to the end", False, f"{describe(one)}: {error!r}")
            pads.all_off()
            tv.undock(8)
            if target:
                device.sh(f"am force-stop {target}")
    device.sh(f"pm grant {device.PKG} {NOTIFY}")
