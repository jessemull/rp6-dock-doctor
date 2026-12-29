"""Each dock extra: applied when docked, put back on undock, and switchable while docked."""

import time

import device
import state
import tv
import ui

ORDER = 50

USE = "Use Extras"
LANDSCAPE = "Lock to Landscape"
DIM = "Turn Off Handheld Screen Sooner"
FAN = "Run Fan Faster"
KEYS = {LANDSCAPE: "tv_landscape", DIM: "handheld_screen_dim", FAN: "fan_performance"}
# What the handheld is set to before docking: values no extra uses, so a restore is visible.
BEFORE = {"accelerometer_rotation": "1", "user_rotation": "3", "screen_off_timeout": "600000"}


def values():
    found = {key: device.setting("system", key) for key in BEFORE}
    found["fan"] = device.sh("getprop persist.vendor.fan.mode").strip()
    return found


def open_tab(**settings):
    state.launch(**settings)
    ui.tap("Extras", wait=2, index=0)


def applied(extra, now, original):
    if extra == LANDSCAPE:
        return now["accelerometer_rotation"] == "0" and now["user_rotation"] == "1"
    if extra == DIM:
        return now["screen_off_timeout"] == "15000"
    return now["fan"] == "performance"


def changed(now, original):
    # The rotation the screen is at moves by itself while auto-rotate is on.
    return {key: now[key] for key in now if key != "user_rotation" and now[key] != original[key]}


def check(report, label, wanted, original):
    now = values()
    wrong = [f"{extra} {'not ' if extra in wanted else ''}applied"
             for extra in (LANDSCAPE, DIM, FAN) if applied(extra, now, original) != (extra in wanted)]
    report.check(label, not wrong, f"{wrong}: {now}, before {original}")


def restored(report, label, original):
    now = values()
    report.check(label, not changed(now, original), f"{changed(now, original)}, before {original}")


def reveal(label):
    """Scrolls the pane until [label] shows; the last extra sits below the fold."""
    for down in (True, False):
        if ui.has(label):
            return True
        ui.scroll(down, times=2)
    return ui.has(label)


def switch(label, wait=4):
    reveal(label)
    ui.tap(label, wait=wait)


def run(report):
    for key, value in BEFORE.items():
        device.put_setting("system", key, value)
    open_tab()
    original = values()
    # The fan option exists only on firmware that has the fan property.
    fan = bool(original["fan"])
    extras = [LANDSCAPE, DIM] + ([FAN] if fan else [])
    for extra in extras:
        report.check(f"Extras tab offers {extra}", reveal(extra), str(ui.texts()[-12:]))
    if not fan:
        report.check("fan option hidden without the fan property", not reveal(FAN))
    report.check("advanced takeover extra is not offered", not ui.has("Retroid Gamepad Takeover"))

    # Choosing extras with Use Extras off applies nothing.
    for extra in extras:
        switch(extra, 1.5)
    report.check("choices saved",
                 all(KEYS[extra] in (state.saved("enabled_system_extra_ids") or "") for extra in extras),
                 str(state.saved("enabled_system_extra_ids")))
    tv.dock()
    check(report, "Use Extras off: docking changes nothing", [], original)

    # Help says a change made now applies at the next dock.
    switch(USE, 6)
    check(report, "Use Extras on while docked: waits for the next dock", [], original)
    tv.undock(8)
    tv.dock()
    check(report, "the next dock applies them", extras, original)
    switch(USE, 6)
    check(report, "Use Extras off while docked: they stay until undock", extras, original)
    tv.undock(8)
    restored(report, "undocking puts everything back", original)

    for extra in extras:
        state.launch(system_extras_enabled=True, enabled_system_extra_ids=[KEYS[extra]])
        tv.dock()
        check(report, f"{extra} alone: applied", [extra], original)
        tv.undock(8)
        restored(report, f"{extra} alone: put back", original)

    state.launch(system_extras_enabled=True,
                 enabled_system_extra_ids=["tv_landscape", "handheld_screen_dim"])
    for turn in range(3):
        tv.dock(6)
        tv.undock(6)
    time.sleep(3)
    restored(report, "after three quick docks the first values are back", original)
