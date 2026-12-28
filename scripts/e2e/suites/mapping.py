"""Button mapping: each preset, a full Press to Map, Reset, and Player 2, checked by what comes out."""

import re
import time

import device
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
PROMPTS = {
    "A Button": "a", "B Button": "b", "X Button": "x", "Y Button": "y",
    "Left Bumper": "leftshoulder", "Right Bumper": "rightshoulder", "Select": "back",
    "Start": "start", "Left Stick Press": "leftstick", "Right Stick Press": "rightstick",
    "Left Trigger": "lefttrigger", "Right Trigger": "righttrigger", "D-Pad Up": "dpup",
    "D-Pad Down": "dpdown", "D-Pad Left": "dpleft", "D-Pad Right": "dpright",
}
STICK_PROMPT = {f"{side} Stick {way}": (f"{side.lower()}{axis}", sign)
                for side in ("Left", "Right")
                for way, axis, sign in (("Up", "y", -1), ("Down", "y", 1),
                                        ("Left", "x", -1), ("Right", "x", 1))}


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
    ui.tap("Controllers", wait=3, index=0)
    buttons = [node for node in ui.nodes() if node.text == "Map" and node.centre[0] > 300]
    # Scrolled down, Player 2's button is the second one showing.
    ui.tap_at(*buttons[player - 1].centre, wait=4)


def pick_preset(name):
    current = next(node for node in ui.nodes()
                   if node.text in ("Standard", "Swap A/B and X/Y", "D-Pad as Left Stick", "Custom")
                   and node.centre[1] > 950)
    ui.tap_at(*current.centre, wait=2)
    ui.tap(name, wait=2.5)


def close():
    ui.tap("Close", wait=3)


def presets(report, pad, mapping):
    plain = {control: control for control in list(KEYS) + ["dpup", "dpdown", "dpleft", "dpright"]}
    open_screen(1)
    report.check("the screen opens with Standard", ui.has("Standard") and ui.has("Press to Map"),
                 str(ui.texts()[-10:]))
    pick_preset("Swap A/B and X/Y")
    close()
    verify(report, "Swap A/B and X/Y preset", pad, mapping, device.BUILT_IN,
           dict(plain, a="b", b="a", x="y", y="x"))

    open_screen(1)
    report.check("the chosen preset is shown again", ui.has("Swap A/B and X/Y"), str(ui.texts()[-8:]))
    pick_preset("D-Pad as Left Stick")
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
    pick_preset("Standard")
    close()
    verify(report, "Standard preset again", pad, mapping, device.BUILT_IN, plain)


def press_to_map(report, pad, mapping):
    open_screen(1)
    ui.tap("Press to Map", wait=3)
    answered = []
    for _ in range(40):
        seen = ui.texts()
        if "Save these buttons?" in seen:
            internal = [text for text in seen if text.endswith(" Axis")]
            report.check("Press to Map names every control the usual way", not internal, str(internal))
            break
        prompt = next((match[1] for text in seen
                       if (match := re.fullmatch(r"Press (.+) on the Controller", text))), None)
        # A stick step is headed with just the direction or the press.
        if not prompt and "Previous" in seen:
            prompt = next((text for text in seen if text in STICK_PROMPT or text in PROMPTS), None)
        if not prompt:
            break
        if prompt in answered:
            report.check("Press to Map takes each input", False, f"still asking for {prompt}")
            break
        answered.append(prompt)
        if prompt in STICK_PROMPT:
            control, sign = STICK_PROMPT[prompt]
        else:
            control, sign = PROMPTS.get(prompt), 1
        if control is None:
            report.check("every prompt is known to the test", False, prompt)
            break
        perform(pad, mapping[SWAP[control]], sign, hold=0.2)
        time.sleep(1.2)
    report.check("Press to Map asked for every control", len(answered) >= 18, str(answered))
    report.check("Press to Map ends by asking to save", ui.has("Save these buttons?"), str(ui.texts()[-8:]))
    ui.tap("Save", wait=3)
    if ui.has("Close"):
        report.check("a remap shows as Custom", ui.has("Custom"), str(ui.texts()[-8:]))
        close()
    swapped = {control: SWAP[control] for control in list(KEYS) + list(AXES)}
    verify(report, "every control remapped by Press to Map", pad, mapping, device.BUILT_IN, swapped)


def reset(report, pad, mapping):
    plain = {control: control for control in list(KEYS) + list(AXES)}
    open_screen(1)
    ui.tap("Reset", wait=2)
    report.check("Reset asks first", ui.has("Reset this controller?"), str(ui.texts()[-8:]))
    ui.tap("Reset", wait=3)
    report.check("after Reset the preset is Standard", ui.has("Standard"), str(ui.texts()[-8:]))
    close()
    verify(report, "Reset puts every control back", pad, mapping, device.BUILT_IN, plain)


def one_control(report, pad, mapping):
    open_screen(1)
    ui.tap("A Button", wait=2.5)
    report.check("tapping a control offers what it can act as",
                 ui.has("Y Button") and ui.has("Cancel") and ui.has("Done"), str(ui.texts()[-10:]))
    ui.tap("Y Button", wait=1.5)
    ui.tap("Done", wait=3)
    close()
    verify(report, "one control remapped by hand", pad, mapping, device.BUILT_IN,
           {"a": "y", "b": "b", "x": "x"})


def session(player):
    """Docked and forwarding, with the pad under test as the given player."""
    # The keys a real Xbox pad sends, in the order its database entry counts them.
    pad, mapping = pads.Pad("E2E Map Pad"), sdl.entry(*pads.XBOX)
    other = pads.Pad("E2E First")
    state.launch([pad, other] if player == 1 else [other, pad],
                 home_as_back=False, combo_hold_kill_app=False)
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
    for part in (presets, press_to_map, reset, one_control):
        try:
            part(report, pad, mapping)
        except (RuntimeError, StopIteration) as error:
            report.check(f"{part.__name__} ran to the end", False, repr(error))
            state.open_app()
    end(pad, other)

    pad, mapping, other = session(2)
    open_screen(2)
    report.check("Player 2's screen opens", ui.has("E2E Map Pad"), str(ui.texts()[:12]))
    pick_preset("Swap A/B and X/Y")
    close()
    verify(report, "a preset for Player 2", pad, mapping, "Dock Pad 2", {"a": "b", "b": "a"})
    end(pad, other)
