"""Each dock extra: applied when docked, put back on undock, and switchable while docked."""

import time

import device
import ids
import state
import tv
import ui

ORDER = 50

LANDSCAPE = "Lock to Landscape"
FAN = "Run Fan Faster"
KEYS = {LANDSCAPE: "tv_landscape", FAN: "fan_performance"}
# What the handheld is set to before docking: values no extra uses, so a restore is visible.
BEFORE = {"accelerometer_rotation": "1", "user_rotation": "3", "screen_off_timeout": "600000"}


def values():
    found = {key: device.setting("system", key) for key in BEFORE}
    found["fan"] = device.sh("getprop persist.vendor.fan.mode").strip()
    return found


def open_tab(**settings):
    state.launch(**settings)
    ui.tap_id(ids.rail("Extras"), wait=2)


def applied(extra, now, original):
    if extra == LANDSCAPE:
        return now["accelerometer_rotation"] == "0" and now["user_rotation"] == "1"
    return now["fan"] == "performance"


def changed(now, original):
    # The rotation the screen is at moves by itself while auto-rotate is on.
    return {key: now[key] for key in now if key != "user_rotation" and now[key] != original[key]}


def check(report, label, wanted, original):
    now = values()
    wrong = [f"{extra} {'not ' if extra in wanted else ''}applied"
             for extra in (LANDSCAPE, FAN) if applied(extra, now, original) != (extra in wanted)]
    report.check(label, not wrong, f"{wrong}: {now}, before {original}")


def restored(report, label, original):
    now = values()
    report.check(label, not changed(now, original), f"{changed(now, original)}, before {original}")


def control(extra):
    return ids.extra(KEYS[extra])


def switch(id, wait=4):
    ui.reveal(id)
    ui.tap_id(id, wait=wait)


def run(report):
    for key, value in BEFORE.items():
        device.put_setting("system", key, value)
    open_tab()
    original = values()
    # The fan option exists only on firmware that has the fan property.
    fan = bool(original["fan"])
    extras = [LANDSCAPE] + ([FAN] if fan else [])
    for extra in extras:
        report.check(f"Extras tab offers {extra}", ui.reveal(control(extra)), str(ui.texts()[-12:]))
    if not fan:
        report.check("fan option hidden without the fan property", not ui.reveal(control(FAN)))
    report.check("advanced takeover extra is not offered", not ui.has_id(ids.extra("gamepad_takeover")))

    # Choosing extras with Use Extras off applies nothing.
    for extra in extras:
        switch(control(extra), 1.5)
    report.check("choices saved",
                 all(KEYS[extra] in (state.saved("enabled_system_extra_ids") or "") for extra in extras),
                 str(state.saved("enabled_system_extra_ids")))
    tv.dock()
    check(report, "Use Extras off: docking changes nothing", [], original)

    # Help says a change made now applies at the next dock.
    switch(ids.USE_EXTRAS, 6)
    check(report, "Use Extras on while docked: waits for the next dock", [], original)
    tv.undock(8)
    tv.dock()
    check(report, "the next dock applies them", extras, original)
    switch(ids.USE_EXTRAS, 6)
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
                 enabled_system_extra_ids=["tv_landscape"])
    for turn in range(3):
        tv.dock(6)
        tv.undock(6)
    time.sleep(3)
    restored(report, "after three quick docks the first values are back", original)
