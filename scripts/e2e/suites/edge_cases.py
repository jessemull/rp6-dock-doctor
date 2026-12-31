"""Unusual timing, unusual controllers and changes made in the middle of a dock session."""

import time

import device
import ids
import pads
import state
import tv
import ui
from suites import mapping

ORDER = 110
SECONDS = 2400

LONG = "E2E Extraordinarily Long Controller Name Pro Wireless Edition Mark Two"


def alive(report, label):
    report.check(f"{label}: the app is still running", bool(device.pid(device.PKG)))


def playing(report, label, pad, output=device.BUILT_IN, seconds=25):
    ok = device.wait_for_decision("Running", seconds)
    report.check(f"{label}: forwarding", ok, device.decision())
    time.sleep(3)
    with pads.Listener() as listener:
        events = listener.during(lambda: pad.press("north"), 1)
    got = {name for name, kind, code, value in events
           if kind == 1 and code == pads.BUTTONS["north"] and value == 1}
    report.check(f"{label}: the controller plays as {output}", output in got, str(sorted(got)))


def idle(report, label):
    report.check(f"{label}: no forwarding left", not device.daemons() and not device.outputs(),
                 f"{device.daemons()} {device.outputs()}")


def quiet(**more):
    return dict(home_as_back=False, combo_hold_kill_app=False, **more)


def start(seats, extra=(), **values):
    """A docked session: a throwaway first pad, then [seats] and [extra], all on."""
    dummy = pads.Pad("E2E First")
    state.launch(seats, **quiet(**values))
    tv.dock()
    dummy.on(3)
    for pad in list(seats) + list(extra):
        pad.on(3)


def stop():
    pads.all_off()
    tv.undock(7)


def rapid_docking(report):
    pad, dummy = pads.Pad("E2E Edge One"), pads.Pad("E2E First")
    state.launch([pad], **quiet())
    dummy.on(3)
    pad.on(3)
    for _ in range(6):
        tv.dock(1)
        tv.undock(1)
    time.sleep(10)
    alive(report, "six quick docks")
    idle(report, "six quick docks, ending undocked")
    tv.dock()
    playing(report, "docking after that", pad)
    for _ in range(4):
        tv.undock(0.3)
        tv.dock(0.3)
    playing(report, "four quick replugs, ending docked", pad)
    report.check("four quick replugs: one forwarding process", len(device.daemons()) == 1,
                 str(device.daemons()))
    stop()
    idle(report, "undocking after that")


def delays(report):
    """Both delays apply to the TV being plugged in and out."""
    pad, dummy = pads.Pad("E2E Edge One"), pads.Pad("E2E First")
    start([pad], connect_debounce_ms=0, disconnect_debounce_ms=0)
    playing(report, "both delays at zero", pad)
    tv.undock(6)
    report.check("both delays at zero: undocking stops forwarding", not device.daemons(), str(device.daemons()))
    tv.dock(3)
    playing(report, "both delays at zero, docked again", pad)
    stop()
    state.launch([pad], **quiet(connect_debounce_ms=5000, disconnect_debounce_ms=5000))
    dummy.on(3)
    pad.on(3)
    tv.dock(1)
    report.check("long connect delay: not forwarding straight away", not device.daemons(), str(device.daemons()))
    playing(report, "long connect delay", pad, seconds=45)
    tv.undock(1)
    report.check("long disconnect delay: still forwarding shortly after", bool(device.daemons()))
    time.sleep(25)
    report.check("long disconnect delay: stops afterwards", not device.daemons(), str(device.daemons()))
    stop()


def many_controllers(report):
    seats = [pads.Pad(f"E2E Edge {letter}") for letter in "ABCD"]
    fifth = pads.Pad("E2E Edge Fifth")
    start(seats, extra=[fifth])
    playing(report, "five controllers, Player 1", seats[0])
    playing(report, "five controllers, Player 4", seats[3], "Dock Pad 4")
    with pads.Listener() as listener:
        events = listener.during(lambda: fifth.press("north"), 1)
    got = {name for name, kind, code, value in events if kind == 1 and value == 1 and name != fifth.name}
    report.check("five controllers: the fifth moves no player",
                 not got & {device.BUILT_IN, "Dock Pad 2", "Dock Pad 3", "Dock Pad 4"}, str(sorted(got)))
    alive(report, "five controllers")
    stop()


def twins(report):
    one, two = pads.Pad("E2E Twin"), pads.Pad("E2E Twin")
    start([one], extra=[two])
    report.check("two identical controllers: playing",
                 ui.wait_for_id(ids.headline("dock_overall_playing"), 20), str(ui.texts()[:8]))
    with pads.Listener() as listener:
        events = listener.during(lambda: (one.press("north"), two.press("north")), 1)
    presses = [name for name, kind, code, value in events
               if name == device.BUILT_IN and code == pads.BUTTONS["north"] and value == 1]
    report.check("two identical controllers: one of them plays", len(presses) >= 1, str(presses))
    ui.tap_id(ids.rail("Controllers"), wait=3)
    alive(report, "two identical controllers, Controllers tab")
    stop()


def connect_order(report):
    a, b, dummy = pads.Pad("E2E Edge A"), pads.Pad("E2E Edge B"), pads.Pad("E2E First")
    state.launch([a, b], **quiet())
    tv.dock()
    dummy.on(3)
    b.on(8)
    a.on(8)
    playing(report, "Player 2 turned on first: Player 1", a)
    playing(report, "Player 2 turned on first: Player 2", b, "Dock Pad 2")
    stop()


def changes_while_docked(report):
    pad = pads.Pad("E2E Edge One")
    start([pad])
    playing(report, "before changing settings", pad)
    before = device.daemons()

    def home_reaches():
        with pads.Listener() as listener:
            events = listener.during(lambda: pad.press("mode"), 1)
        return any(name == device.BUILT_IN and code == pads.BUTTONS["mode"] for name, kind, code, value in events)

    state.open_app()
    ui.tap_id(ids.rail("Gestures"), wait=2)
    ui.tap_id(ids.GESTURE_HOME_AS_BACK, wait=4)
    report.check("Home As Back switched on while docked applies at once", not home_reaches())
    state.open_app()
    ui.tap_id(ids.rail("Gestures"), wait=2)
    ui.tap_id(ids.GESTURE_HOME_AS_BACK, wait=4)
    report.check("and off again", home_reaches())
    report.check("without restarting forwarding", device.daemons() == before, f"{before} then {device.daemons()}")
    stop()


def docking_during_screens(report):
    pad, dummy = pads.Pad("E2E Edge One"), pads.Pad("E2E First")
    state.launch([pad], setup_completed=False, **quiet())
    dummy.on(3)
    pad.on(3)
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    tv.dock(10)
    report.check("docking during Setup: Setup stays open", ui.has_id(ids.wizard_step(1)), str(ui.texts()[:8]))
    tv.undock(8)
    report.check("undocking during Setup: Setup stays open", ui.has_id(ids.wizard_step(1)), str(ui.texts()[:8]))
    stop()

    start([pad])
    time.sleep(5)
    mapping.open_screen(1)
    opened = ui.has_id(ids.SETUP_MAP_ALL)
    report.check("mapping screen opens while docked", opened, str(ui.texts()[-8:]))
    tv.undock(8)
    alive(report, "undocking on the mapping screen")
    report.check("undocking on the mapping screen: no crash and a usable screen", bool(ui.texts()),
                 str(ui.texts()[:8]))
    tv.dock(10)
    playing(report, "docking again after the mapping screen", pad)
    stop()


def missing_app(report):
    ghost = "com.example.not.installed"
    pad = pads.Pad("E2E Edge One")
    start([pad], auto_close_app_names=[ghost], hook_package_names=[ghost])
    playing(report, "Auto-Close lists an uninstalled app", pad)
    state.open_app()
    ui.tap_id(ids.rail("Emulators"), wait=2)
    alive(report, "Auto-Close tab with an uninstalled app")
    print(f"   Auto-Close tab shows: {ui.texts()[-8:]}", flush=True)
    stop()


def large_text(report):
    device.put_setting("system", "font_scale", "1.3")
    pad = pads.Pad(LONG)
    start([pad])
    try:
        time.sleep(5)
        state.open_app()
        for tab in ("Dock", "Gestures", "Controllers", "Extras", "Emulators", "Settings", "Help"):
            ui.tap_id(ids.rail(tab), wait=2)
            alive(report, f"largest text, {tab}")
            ui.screenshot(state.OUT / f"large-{tab}.png")
        playing(report, "a very long controller name", pad)
    finally:
        device.put_setting("system", "font_scale", "1.0")
    stop()


def focus_on_connect(report):
    state.launch(**quiet())
    ui.tap_id(ids.rail("Settings"), wait=2)
    for _ in range(3):
        ui.key("DPAD_DOWN")
    before = ui.ring()
    pad = pads.Pad("E2E Edge One").on(6)
    after = ui.ring()
    report.check("a controller connecting on Settings keeps the highlight", before and before == after,
                 f"{before} then {after}")
    pad.off()


def unknown_controller(report):
    pad = pads.Pad("E2E Unknown", pads.UNKNOWN)
    start([pad])
    time.sleep(8)
    mapping.open_screen(1)
    for turn in (1, 2):
        if not ui.has_id(ids.SETUP_MAP_ALL):
            report.check(f"unknown controller: Press to Map offered, time {turn}", False, str(ui.texts()[-8:]))
            break
        ui.tap_id(ids.SETUP_MAP_ALL, wait=3)
        report.check(f"unknown controller: Press to Map starts, time {turn}", not ui.has_id(ids.SETUP_MAP_ALL),
                     str(ui.texts()[-8:]))
        ui.key("BACK", wait=3)
        if not ui.has_id(ids.SETUP_MAP_ALL):
            mapping.open_screen(1)
    alive(report, "unknown controller")
    stop()


def stick_and_dpad(report):
    pad = pads.Pad("E2E Edge One")
    start([pad])
    time.sleep(8)
    mapping.open_screen(1)
    mapping.pick_preset(mapping.DPAD)
    mapping.close()
    time.sleep(5)
    with pads.Listener() as listener:
        def brush():
            pad.event(3, pads.HAT_Y, -1)
            pad.event(3, pads.LY, 3000)
            pad.event(3, pads.LY, 0)
            pad.event(3, pads.HAT_Y, 0)

        events = listener.during(brush, 1.5)
    moves = [value for name, kind, code, value in events if name == device.BUILT_IN and kind == 3 and code == 1]
    report.check("D-pad as stick while brushing the stick: stick ends at rest", bool(moves) and moves[-1] == 0,
                 str(moves))
    stop()


def mouse_leftovers(report):
    pad = pads.Pad("E2E Edge One")
    start([pad], virtual_mouse=True)
    playing(report, "virtual mouse", pad)

    def toggle():
        for name in ("l3", "r3"):
            pad.event(1, pads.BUTTONS[name], 1)
        time.sleep(1.2)
        for name in ("r3", "l3"):
            pad.event(1, pads.BUTTONS[name], 0)
        time.sleep(2)

    toggle()
    with pads.Listener() as listener:
        listener.names = device.input_nodes()
        report.check("virtual mouse: L3 + R3 adds a mouse",
                     "RP6 Dock Doctor Mouse" in listener.names.values(), str(listener.names))

        def leave_while_holding():
            pad.event(1, pads.BUTTONS["south"], 1)
            toggle()
            pad.event(1, pads.BUTTONS["south"], 0)

        events = listener.during(leave_while_holding, 1.5)
    clicks = [value for name, kind, code, value in events if name == "RP6 Dock Doctor Mouse" and code == 272]
    report.check("leaving the virtual mouse while holding A leaves no click held",
                 not clicks or clicks[-1] == 0, str(clicks))
    stop()


def run(report):
    for part in (rapid_docking, delays, many_controllers, twins, connect_order, changes_while_docked,
                 docking_during_screens, missing_app, large_text, focus_on_connect, unknown_controller,
                 stick_and_dpad, mouse_leftovers):
        print(f"   {part.__name__}", flush=True)
        try:
            part(report)
        except device.Lost:
            raise
        except Exception as error:
            report.check(f"{part.__name__} ran to the end", False, repr(error))
            stop()
