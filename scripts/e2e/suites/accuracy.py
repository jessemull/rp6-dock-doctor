"""Every control of four common controller types comes out as the matching built-in control."""

import device
import pads
import sdl
import state
import tv

ORDER = 20

# Database name to the built-in controller's key code.
BUTTONS = {
    "a": 304, "b": 305, "x": 307, "y": 308, "leftshoulder": 310, "rightshoulder": 311,
    "back": 314, "start": 315, "leftstick": 317, "rightstick": 318,
}
# Database name to the built-in controller's axis code.
STICKS = {"leftx": 0, "lefty": 1, "rightx": 2, "righty": 5}
TRIGGERS = {"lefttrigger": 10, "righttrigger": 9}
DPAD = {"dpup": (17, -1), "dpdown": (17, 1), "dpleft": (16, -1), "dpright": (16, 1)}
# The same directions as buttons, on a built-in controller with a D-pad of buttons.
DPAD_KEYS = {"dpup": 544, "dpdown": 545, "dpleft": 546, "dpright": 547}
HAT_BITS = {"1": (pads.HAT_Y, -1), "4": (pads.HAT_Y, 1), "8": (pads.HAT_X, -1), "2": (pads.HAT_X, 1)}
BRANDS = [("Xbox", pads.XBOX), ("PlayStation", pads.DS4), ("Switch", pads.SWITCH)]


def send(pad, source):
    """Operates the control the database names, to its far end, and returns it to rest."""
    if source.startswith("b"):
        code = pad.keys[int(source[1:])]
        pad.event(1, code, 1)
        pad.event(1, code, 0)
    elif source.startswith("h"):
        code, value = HAT_BITS[source.split(".")[1]]
        pad.event(3, code, value)
        pad.event(3, code, 0)
    else:
        code = pad.axes[int(source.lstrip("+-~").rstrip("~")[1:])]
        low, high = pad.range(code)
        pad.event(3, code, high)
        pad.event(3, code, 0 if low == 0 else 0)


def outputs(events, output_name):
    return [(kind, code, value) for name, kind, code, value in events if name == output_name]


def check_pad(report, label, pad, mapping, output, listener):
    wrong = []
    for control, expected in BUTTONS.items():
        if control not in mapping:
            continue
        got = outputs(listener.during(lambda: send(pad, mapping[control]), 0.35), output)
        pressed = sorted({code for kind, code, value in got if kind == 1 and value == 1})
        if pressed != [expected]:
            wrong.append(f"{control}: {pressed} not [{expected}]")
    report.check(f"{label}: buttons", not wrong, "; ".join(wrong))
    wrong = []
    for control, axis in {**STICKS, **TRIGGERS}.items():
        got = outputs(listener.during(lambda: send(pad, mapping[control]), 0.35), output)
        # send() pushes an axis to its high end, which the database marks ~ when it runs backwards.
        sign = -1 if mapping[control].endswith("~") else 1
        moved = {(code, 1 if value > 0 else -1) for kind, code, value in got if kind == 3 and value != 0}
        if moved != {(axis, sign)}:
            wrong.append(f"{control}: axes {sorted(moved)} not [{(axis, sign)}]")
    report.check(f"{label}: sticks and triggers", not wrong, "; ".join(wrong))
    wrong = []
    for control, (axis, direction) in DPAD.items():
        got = outputs(listener.during(lambda: send(pad, mapping[control]), 0.35), output)
        hats = {(code, value) for kind, code, value in got if kind == 3 and value != 0}
        keys = {code for kind, code, value in got if kind == 1 and value == 1}
        if (hats, keys) not in (({(axis, direction)}, set()), (set(), {DPAD_KEYS[control]})):
            wrong.append(f"{control}: {sorted(hats)} {sorted(keys)}")
    report.check(f"{label}: D-pad", not wrong, "; ".join(wrong))


def run(report):
    quiet = dict(home_as_back=False, combo_hold_kill_app=False)
    for brand, identity in BRANDS:
        for player in (1, 2):
            pad, mapping = sdl.controller(f"E2E {brand}", identity)
            other = pads.Pad("E2E First")
            seats = [pad, other] if player == 1 else [other, pad]
            state.launch(seats, **quiet)
            tv.dock()
            # The firmware rewrites whichever pad connects first; keep that away from the one
            # under test, so it is the app's mapping that is measured.
            other.on()
            pad.on(12)
            # The firmware republishing a pad restarts forwarding once; give it time to settle.
            running = device.wait_for_decision("Running", 20)
            report.check(f"{brand} P{player}: forwarding", running, device.decision())
            output = device.BUILT_IN if player == 1 else "Dock Pad 2"
            with pads.Listener() as listener:
                check_pad(report, f"{brand} P{player}", pad, mapping, output, listener)
            pad.off(2)
            other.off(2)
            tv.undock(4)
