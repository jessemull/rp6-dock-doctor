"""The four button shortcuts on the forwarded controller, each with its setting off and on."""

import time

import device
import ids
import pads
import state
import tv
import ui

ORDER = 40

MOUSE = "RP6 Dock Doctor Mouse"
BTN_LEFT, BTN_RIGHT, REL_X, REL_WHEEL = 272, 273, 0, 8


def to_target(events):
    return [(kind, code, value) for name, kind, code, value in events if name == device.BUILT_IN]


def chord(pad, first, second, seconds):
    for name in (first, second):
        pad.event(1, pads.BUTTONS[name], 1)
    time.sleep(seconds)
    for name in (second, first):
        pad.event(1, pads.BUTTONS[name], 0)


def connect(report, label, first, pad):
    tv.dock()
    first.on()
    pad.on(12)
    report.check(f"{label}: forwarding", device.wait_for_decision("Running", 20), device.decision())


def disconnect(first, pad):
    pad.off(2)
    first.off(2)
    tv.undock(4)


def session(**gestures):
    """Setup's first page is in front: Back shows there and a stray press changes nothing."""
    first, pad = pads.Pad("E2E First"), pads.Pad("E2E Gesture Pad")
    values = dict(home_as_back=False, select_l1_back=False, select_r1_home=False, virtual_mouse=False)
    values.update(gestures)
    # Player 1 is the pad that connects second, out of the firmware's reach.
    state.launch([pad], setup_completed=False, **values)
    return first, pad


def home(report, listener, pad, on):
    events = to_target(listener.during(lambda: pad.press("mode"), 1.5))
    forwarded = (1, pads.BUTTONS["mode"], 1) in events
    if not on:
        report.check("Home as Back off: Home is forwarded", forwarded, str(events))
        return
    report.check("Home as Back: Home is not forwarded", not forwarded, str(events))
    report.check("Home as Back: a press goes back", ui.wait_for_id(ids.DIALOG_LEAVE_SETUP, 6), str(ui.texts()[-8:]))
    ui.key("BACK", wait=1.5)
    pad.press("mode", hold=1.5, wait=2.5)
    report.check("Home as Back: a long press does nothing",
                 not ui.has_id(ids.DIALOG_LEAVE_SETUP) and device.front() == device.PKG, str(ui.texts()[-8:]))


def home_suite(report):
    for on in (True, False):
        first, pad = session(home_as_back=on)
        connect(report, f"Home as Back {'on' if on else 'off'}", first, pad)
        with pads.Listener() as listener:
            home(report, listener, pad, on)
        disconnect(first, pad)


def back_suite(report):
    for on in (True, False):
        first, pad = session(select_l1_back=on)
        connect(report, f"Select + L1 {'on' if on else 'off'}", first, pad)
        chord(pad, "select", "l1", 0.4)
        time.sleep(1.5)
        report.check("Select + L1: a short hold does nothing", not ui.has_id(ids.DIALOG_LEAVE_SETUP), str(ui.texts()[-8:]))
        chord(pad, "select", "l1", 1.6)
        report.check(f"Select + L1 {'goes back' if on else 'off: nothing happens'}",
                     ui.wait_for_id(ids.DIALOG_LEAVE_SETUP, 6) == on, str(ui.texts()[-8:]))
        disconnect(first, pad)


def home_combo_suite(report):
    for on in (True, False):
        first, pad = session(select_r1_home=on)
        connect(report, f"Select + R1 {'on' if on else 'off'}", first, pad)
        running = device.pid(device.PKG)
        chord(pad, "select", "r1", 0.4)
        time.sleep(1.5)
        report.check("Select + R1: a short hold does nothing", device.front() == device.PKG, device.front())
        chord(pad, "select", "r1", 1.6)
        time.sleep(2)
        front, home = device.front(), device.home()
        report.check(f"Select + R1 {'goes to the home screen' if on else 'off: nothing happens'}",
                     bool(home) and front == (home if on else device.PKG), f"{front}, home is {home}")
        report.check("Select + R1: the app is still running", running and device.pid(device.PKG) == running)
        disconnect(first, pad)


def mouse_nodes():
    return [name for name in device.input_nodes().values() if name == MOUSE]


def mouse_events(listener, action):
    listener.names = device.input_nodes()
    events = listener.during(action, 1)
    mouse = [(kind, code, value) for name, kind, code, value in events if name == MOUSE]
    return mouse, to_target(events)


def mouse_suite(report):
    first, pad = session(virtual_mouse=False)
    connect(report, "Virtual Mouse off", first, pad)
    chord(pad, "l3", "r3", 1.6)
    time.sleep(2)
    report.check("Virtual Mouse off: no mouse appears", not mouse_nodes())
    disconnect(first, pad)

    first, pad = session(virtual_mouse=True)
    connect(report, "Virtual Mouse", first, pad)
    with pads.Listener() as listener:
        chord(pad, "l3", "r3", 1.6)
        time.sleep(2.5)
        report.check("Virtual Mouse: L3 + R3 adds a mouse", bool(mouse_nodes()))
        for name, action, wanted in (
            ("the left stick moves the pointer", lambda: pad.axis(pads.LX, 32767, 0.3),
             lambda kind, code, value: kind == 2 and code == REL_X and value > 0),
            ("the right stick scrolls", lambda: pad.axis(pads.RY, 32767, 0.6),
             lambda kind, code, value: kind == 2 and code == REL_WHEEL),
            ("A clicks", lambda: pad.press("south"),
             lambda kind, code, value: kind == 1 and code == BTN_LEFT and value == 1),
            ("B right-clicks", lambda: pad.press("east"),
             lambda kind, code, value: kind == 1 and code == BTN_RIGHT and value == 1),
        ):
            mouse, target = mouse_events(listener, action)
            report.check(f"Virtual Mouse: {name}", any(wanted(*event) for event in mouse),
                         str(mouse[:6]))
            report.check(f"Virtual Mouse: {name}, nothing forwarded",
                         not [event for event in target if event[2]], str(target[:6]))
        chord(pad, "l3", "r3", 1.6)
        time.sleep(2.5)
        listener.names = device.input_nodes()
        events = to_target(listener.during(lambda: pad.press("south"), 1))
        report.check("Virtual Mouse: L3 + R3 again returns the controller",
                     (1, pads.BUTTONS["south"], 1) in events, str(events[:6]))
    disconnect(first, pad)


def run(report):
    home_suite(report)
    back_suite(report)
    mouse_suite(report)
    home_combo_suite(report)
