"""Button mapping: each preset, a full Press to Map, Reset, and Player 2, checked by what comes out."""

import time

import device
import ids
import pads
import sdl
import state
import tv
import ui

ORDER = 95

# What the built-in controller shows for each control when nothing is remapped.
KEYS = {"a": 304, "b": 305, "x": 307, "y": 308, "leftshoulder": 310, "rightshoulder": 311,
        "back": 314, "start": 315, "leftstick": 317, "rightstick": 318}
AXES = {"leftx": 0, "lefty": 1, "rightx": 2, "righty": 5, "lefttrigger": 10, "righttrigger": 9,
        "dpleft": 16, "dpright": 16, "dpup": 17, "dpdown": 17}
SIGNS = {"dpleft": -1, "dpright": 1, "dpup": -1, "dpdown": 1}
# The control to operate when Press to Map asks for one: each pair swapped.
PAIRS = [("a", "b"), ("x", "y"), ("leftshoulder", "rightshoulder"), ("back", "start"),
         ("leftstick", "rightstick"), ("lefttrigger", "righttrigger"), ("dpup", "dpdown"),
         ("dpleft", "dpright"), ("leftx", "rightx"), ("lefty", "righty")]
SWAP = {one: other for pair in PAIRS for one, other in (pair, pair[::-1])}
STICKS = ("leftx", "lefty", "rightx", "righty")
# The Retroid's rear buttons, and what the built-in controller shows for each.
REAR = {"m1": 309, "m2": 306}
# The preset menu's options, in order.
STANDARD, SWAP_FACES, DPAD, CUSTOM = range(4)


def perform(pad, source, sign=1, hold=0.15):
    """Operates the physical control behind a database entry such as b0, h0.4 or a3."""
    if source.startswith("b"):
        code = pad.keys[int(source[1:])]
        pad.event(1, code, 1)
        time.sleep(hold)
        pad.event(1, code, 0)
        return
    if source.startswith("h"):
        code, value = {"1": (pads.HAT_Y, -1), "4": (pads.HAT_Y, 1), "8": (pads.HAT_X, -1),
                       "2": (pads.HAT_X, 1)}[source.split(".")[1]]
    else:
        code = pad.axes[int(source.lstrip("+-~").rstrip("~")[1:])]
        low, high = pad.range(code)
        value = high if sign > 0 else low
    pad.event(3, code, value)
    time.sleep(hold)
    pad.event(3, code, 0)


def came_out(listener, pad, source, output):
    events = listener.during(lambda: perform(pad, source), 0.35)
    keys = {code for name, kind, code, value in events if name == output and kind == 1 and value == 1}
    moved = {(code, 1 if value > 0 else -1) for name, kind, code, value in events
             if name == output and kind == 3 and value != 0}
    return keys, moved


def verify(report, label, pad, mapping, output, becomes):
    """[becomes] maps a physical control to the built-in control it should now act as."""
    wrong = []
    with pads.Listener() as listener:
        for control, target in becomes.items():
            keys, moved = came_out(listener, pad, mapping[control], output)
            if target in KEYS:
                ok = keys == {KEYS[target]}
            elif target in SIGNS:
                ok = (AXES[target], SIGNS[target]) in moved
            else:
                ok = {code for code, _ in moved} == {AXES[target]}
            if not ok:
                wrong.append(f"{control}: keys {sorted(keys)} axes {sorted(moved)}, wanted {target}")
    report.check(label, not wrong, "; ".join(wrong))


def open_screen(player):
    state.open_app()
    ui.tap_id(ids.rail("Controllers"), wait=3)
    ui.reveal(ids.slot(player, "map"))
    ui.tap_id(ids.slot(player, "map"), wait=4)


def pick_preset(index):
    ui.tap_id(ids.PRESET_FIELD, wait=2)
    ui.tap_id(ids.preset(index), wait=2.5)


def preset_in_force():
    """Opens the preset menu, reads which option is chosen, and closes it."""
    ui.tap_id(ids.PRESET_FIELD, wait=2)
    chosen = next((index for index in range(4)
                   if (node := ui.find(ids.preset(index))) and node.checked), None)
    ui.key("BACK", wait=1.5)
    return chosen


def close():
    ui.tap_id(ids.SETUP_CLOSE, wait=3)


def presets(report, pad, mapping):
    plain = {control: control for control in list(KEYS) + ["dpup", "dpdown", "dpleft", "dpright"]}
    open_screen(1)
    offered = ui.has_id(ids.SETUP_MAP_ALL)
    report.check("the screen opens with Standard", preset_in_force() == STANDARD and offered,
                 str(ui.texts()[-10:]))
    pick_preset(SWAP_FACES)
    close()
    verify(report, "Swap A/B and X/Y preset", pad, mapping, device.BUILT_IN,
           dict(plain, a="b", b="a", x="y", y="x"))

    open_screen(1)
    report.check("the chosen preset is shown again", preset_in_force() == SWAP_FACES, str(ui.texts()[-8:]))
    pick_preset(DPAD)
    close()
    # The D-pad now moves the left stick.
    expected = {control: control for control in KEYS}
    stick = []
    with pads.Listener() as listener:
        for control, axis, sign in (("dpup", 1, -1), ("dpdown", 1, 1), ("dpleft", 0, -1), ("dpright", 0, 1)):
            keys, moved = came_out(listener, pad, mapping[control], device.BUILT_IN)
            if (axis, sign) not in moved:
                stick.append(f"{control}: {sorted(moved)}")
    report.check("D-Pad as Left Stick preset: D-pad moves the stick", not stick, "; ".join(stick))
    verify(report, "D-Pad as Left Stick preset: buttons unchanged", pad, mapping, device.BUILT_IN, expected)

    open_screen(1)
    pick_preset(STANDARD)
    close()
    verify(report, "Standard preset again", pad, mapping, device.BUILT_IN, plain)


def rename(report, pad, mapping):
    """The mapping screen's own Rename. Reset below leaves the name alone."""
    open_screen(1)
    ui.tap_id(ids.SETUP_RENAME, wait=2)
    ui.type_name("Couch Pad")
    report.check("Rename shows the new name on the mapping screen",
                 ui.has_id(ids.SETUP_CLOSE) and ui.has("Couch Pad"), str(ui.texts()[:12]))
    report.check("Rename saves it", state.saved(pad.id, "pad_names") == "Couch Pad",
                 repr(state.saved(pad.id, "pad_names")))
    close()


def press_to_map(report, pad, mapping):
    open_screen(1)
    ui.tap_id(ids.SETUP_MAP_ALL, wait=3)
    answered = []
    for _ in range(40):
        if ui.has_id(ids.DIALOG_SAVE_MAPPING):
            internal = [text for text in ui.texts() if text.endswith(" Axis")]
            report.check("Press to Map names every control the usual way", not internal, str(internal))
            break
        # The step being asked for, as ROLE:DIRECTION.
        step = ui.state(ids.SETUP_STEP)
        if not step:
            break
        if step in answered:
            report.check("Press to Map takes each input", False, f"still asking for {step}")
            break
        answered.append(step)
        role, direction = step.split(":")
        control = role.lower()
        if control in REAR:
            ui.tap_id(ids.SETUP_NEXT, wait=1.5)
            continue
        if control not in SWAP:
            report.check("every step is known to the test", False, step)
            break
        sign = int(direction) if control in STICKS else 1
        perform(pad, mapping[SWAP[control]], sign, hold=0.2)
        time.sleep(1.2)
    report.check("Press to Map asked for every control", len(answered) >= 18, str(answered))
    asked = {step.split(":")[0].lower() for step in answered}
    report.check("Press to Map asks for M1 and M2", set(REAR) <= asked, str(answered))
    report.check("Press to Map ends by asking to save", ui.has_id(ids.DIALOG_SAVE_MAPPING), str(ui.texts()[-8:]))
    ui.tap_id(ids.DIALOG_CONFIRM, wait=3)
    if ui.has_id(ids.SETUP_CLOSE):
        report.check("a remap shows as Custom", preset_in_force() == CUSTOM, str(ui.texts()[-8:]))
        close()
    swapped = {control: SWAP[control] for control in list(KEYS) + list(AXES)}
    verify(report, "every control remapped by Press to Map", pad, mapping, device.BUILT_IN, swapped)


def reset(report, pad, mapping):
    plain = {control: control for control in list(KEYS) + list(AXES)}
    open_screen(1)
    ui.tap_id(ids.RESET_FOOTER, wait=2)
    report.check("Reset asks first", ui.has_id(ids.RESET_CONFIRM), str(ui.texts()[-8:]))
    ui.tap_id(ids.RESET_CONFIRM, wait=3)
    report.check("after Reset the preset is Standard", preset_in_force() == STANDARD, str(ui.texts()[-8:]))
    close()
    verify(report, "Reset puts every control back", pad, mapping, device.BUILT_IN, plain)


def one_control(report, pad, mapping):
    open_screen(1)
    ui.tap_id(ids.callout("A"), wait=2.5)
    report.check("tapping a control offers what it can act as",
                 all(ui.has_id(id) for id in (ids.change("Y"), ids.CHANGE_CANCEL, ids.CHANGE_DONE)),
                 str(ui.texts()[-10:]))
    ui.tap_id(ids.change("Y"), wait=1.5)
    ui.tap_id(ids.CHANGE_DONE, wait=3)
    close()
    verify(report, "one control remapped by hand", pad, mapping, device.BUILT_IN,
           {"a": "y", "b": "b", "x": "x"})


def assign(control, role):
    ui.tap_id(ids.callout(control), wait=2.5)
    ui.tap_id(ids.change(role), wait=1.5)
    ui.tap_id(ids.CHANGE_DONE, wait=3)


def rear_keys(report, pad, mapping):
    """Select as M1 and Start as M2 press the Retroid's rear buttons."""
    open_screen(1)
    assign("VIEW", "M1")
    assign("MENU", "M2")
    close()
    wrong = []
    with pads.Listener() as listener:
        for control, rear in (("back", "m1"), ("start", "m2")):
            keys, _ = came_out(listener, pad, mapping[control], device.BUILT_IN)
            if keys != {REAR[rear]}:
                wrong.append(f"{control}: keys {sorted(keys)}, wanted {REAR[rear]}")
    report.check("buttons mapped to M1 and M2 press the rear buttons", not wrong, "; ".join(wrong))


def left_settings(pad, source):
    """Whether one press goes from Android's Settings to the home screen it was opened from."""
    device.sh("input keyevent HOME; sleep 1; am start -a android.settings.SETTINGS >/dev/null 2>&1")
    time.sleep(3)
    before = device.front()
    perform(pad, source)
    time.sleep(2)
    home = device.home()
    return before == "com.android.settings" and bool(home) and device.front() == home


def system_keys(report, pad, mapping, player=1):
    """Select as Home and Start as Back: they work in other apps and never throw the user off the screen."""
    who = f"Player {player}"
    open_screen(player)
    assign("VIEW", "SYSTEM_HOME")
    assign("MENU", "SYSTEM_BACK")
    for control in ("back", "start"):
        perform(pad, mapping[control])
        time.sleep(1.5)
        report.check(f"{who}: {control} mapped to a system button stays on the mapping screen",
                     device.front() == device.PKG and ui.has_id(ids.SETUP_CLOSE), device.front())
        if not ui.has_id(ids.SETUP_CLOSE):
            open_screen(player)
    close()
    report.check(f"{who}: Select mapped to Home goes home", left_settings(pad, mapping["back"]), device.front())
    report.check(f"{who}: Start mapped to Back goes back", left_settings(pad, mapping["start"]), device.front())


def session(player):
    """Docked and forwarding, with the pad under test as the given player."""
    # The keys a real Xbox pad sends, in the order its database entry counts them.
    pad, mapping = pads.Pad("E2E Map Pad"), sdl.entry(*pads.XBOX)
    other = pads.Pad("E2E First")
    state.launch([pad, other] if player == 1 else [other, pad],
                 home_as_back=False, select_r1_home=False)
    tv.dock()
    other.on()
    pad.on(12)
    device.wait_for_decision("Running", 20)
    return pad, mapping, other


def end(pad, other):
    pad.off(2)
    other.off(2)
    tv.undock(4)


def run(report):
    pad, mapping, other = session(1)
    for part in (presets, rename, press_to_map, reset, one_control, rear_keys, system_keys):
        try:
            part(report, pad, mapping)
        except (RuntimeError, StopIteration) as error:
            report.check(f"{part.__name__} ran to the end", False, repr(error))
            state.open_app()
    end(pad, other)

    pad, mapping, other = session(2)
    open_screen(2)
    report.check("Player 2's screen opens", ui.has("E2E Map Pad"), str(ui.texts()[:12]))
    pick_preset(SWAP_FACES)
    close()
    verify(report, "a preset for Player 2", pad, mapping, "Dock Pad 2", {"a": "b", "b": "a"})
    system_keys(report, pad, mapping, 2)
    end(pad, other)
