"""Each dock extra: applied while docked, changed while docked, and put back."""

import time

import device
import ids
import state
import tv
import ui

ORDER = 50

# What the handheld is set to before docking. The fan starts on Sport, which the firmware never picks by
# itself, so a fan that is not put back after a performance change shows. Performance can only start on
# one of its own options. The firmware sets the fan when performance changes, so the fan is last.
BEFORE = {
    "accelerometer_rotation": "1", "user_rotation": "3", "performance_mode": "0",
    "min_refresh_rate": "90.0", "peak_refresh_rate": "90.0", "is_charging_separation": "0",
    "joystick_light_enabled": "1,1", "vibrate_on": "1", "zen_mode": "0", "fan_speed": "33", "fan_mode": "5",
}
DEBUG_MODE = "persist.vendor.debug.mode"
SWITCHES = {
    "tv_landscape": {"accelerometer_rotation": "0", "user_rotation": "1"},
    "charge_separation": {"is_charging_separation": "1"},
    "stick_lights": {"joystick_light_enabled": "0,0"},
    "vibration": {"vibrate_on": "0"},
    "do_not_disturb": {"zen_mode": "1"},
}
OPTIONS = {
    ("performance", "performance"): {"performance_mode": "1", DEBUG_MODE: "1"},
    ("performance", "high"): {"performance_mode": "2", DEBUG_MODE: "2"},
    ("performance", "standard"): {"performance_mode": "0", DEBUG_MODE: "0"},
    ("fan", "quiet"): {"fan_mode": "1"},
    ("fan", "smart"): {"fan_mode": "4"},
    ("fan", "sport"): {"fan_mode": "5"},
    ("fan", "customize"): {"fan_mode": "6", "fan_speed": "50"},
    ("refresh_rate", "hz_60"): {"min_refresh_rate": "60.0", "peak_refresh_rate": "60.0"},
    ("refresh_rate", "hz_120"): {"min_refresh_rate": "120.0", "peak_refresh_rate": "120.0"},
}


def namespace(key):
    return "global" if key == "zen_mode" else "system"


def values():
    found = {key: device.setting(namespace(key), key) for key in BEFORE}
    found[DEBUG_MODE] = device.sh(f"getprop {DEBUG_MODE}").strip()
    return found


def open_tab(**settings):
    state.launch(**settings)
    ui.tap_id(ids.rail("Extras"), wait=2)


def check(report, label, wanted, original, seconds=12):
    """Everything in [wanted] is set and everything else is as it was, within [seconds]."""
    expected = {**original, **wanted}
    if "user_rotation" not in wanted:
        # The rotation the screen is at moves by itself while auto-rotate is on.
        expected.pop("user_rotation")
    end = time.time() + seconds
    while True:
        now = values()
        wrong = {key: f"{now[key]}, not {value}" for key, value in expected.items() if now[key] != value}
        if not wrong or time.time() > end:
            break
        time.sleep(1)
    report.check(label, not wrong, str(wrong))


def switch(id, wait=1.5):
    ui.reveal(id)
    ui.tap_id(id, wait=wait)


def choose(extra, option):
    switch(ids.extra(extra))
    ui.tap_id(ids.extra_option(extra, option), wait=1.5)


def offers(extra, option):
    switch(ids.extra(extra))
    shown = ui.has_id(ids.extra_option(extra, option))
    ui.key("BACK")
    return shown


def run(report):
    state.put_settings([[namespace(key), key, value] for key, value in BEFORE.items()])
    open_tab()
    original = values()
    extras = list(SWITCHES) + ["performance", "fan", "refresh_rate"]
    for extra in extras:
        report.check(f"Extras tab offers {extra}", ui.reveal(ids.extra(extra)), str(ui.texts()[-12:]))
    report.check("advanced takeover extra is not offered", not ui.has_id(ids.extra("gamepad_takeover")))

    choices(report, original)
    while_docked(report, original)

    state.launch(system_extras_enabled=True, enabled_system_extra_ids=list(SWITCHES),
                 system_extra_choices=["performance=high", "fan=quiet", "refresh_rate=hz_60"])
    wanted = {**OPTIONS["performance", "high"], **OPTIONS["fan", "quiet"], **OPTIONS["refresh_rate", "hz_60"]}
    for values_of_one in SWITCHES.values():
        wanted.update(values_of_one)
    tv.dock()
    check(report, "every extra together: applied", wanted, original)
    device.sh(f"am force-stop {device.PKG}")
    state.open_app()
    check(report, "after a force stop they are still applied", wanted, original)
    tv.undock(8)
    check(report, "every extra together: put back", {}, original)

    for turn in range(3):
        tv.dock(6)
        tv.undock(6)
    check(report, "after three quick docks the first values are back", {}, original)

    device.put_setting("global", "zen_mode", "2")
    state.launch(system_extras_enabled=True, enabled_system_extra_ids=["do_not_disturb"])
    tv.dock()
    tv.undock(8)
    left = device.setting("global", "zen_mode")
    report.check("Do Not Disturb that was already on is left alone", left == "2", left)


def choices(report, original):
    """What can be chosen, with Use Extras off so nothing is applied."""
    report.check("Fan Off needs Standard performance", not offers("fan", "off"))
    choose("performance", "standard")
    report.check("Standard performance offers Fan Off", offers("fan", "off"))
    choose("fan", "off")
    choose("performance", "high")
    saved = state.saved("system_extra_choices") or ""
    report.check("leaving Standard puts Fan back to Match Handheld",
                 "performance=high" in saved and "fan=" not in saved, saved)
    choose("performance", "match")
    choose("fan", "customize")
    report.check("Customize shows the fan speed", ui.reveal(ids.extra_number("fan")))
    choose("fan", "match")
    report.check("Match Handheld hides it", not ui.has_id(ids.extra_number("fan")))
    switch(ids.extra("stick_lights"))
    tv.dock()
    check(report, "Use Extras off: docking changes nothing", {}, original, seconds=1)


def while_docked(report, original):
    """Docked, with stick lights chosen and Use Extras off: each change shows right away."""
    lights = SWITCHES["stick_lights"]
    switch(ids.USE_EXTRAS)
    check(report, "Use Extras on while docked: applied right away", lights, original)
    switch(ids.USE_EXTRAS)
    check(report, "Use Extras off while docked: put back right away", {}, original)
    switch(ids.extra("stick_lights"))
    switch(ids.USE_EXTRAS)

    for extra, wanted in SWITCHES.items():
        switch(ids.extra(extra))
        check(report, f"{extra} on while docked", wanted, original)
        switch(ids.extra(extra))
        check(report, f"{extra} off while docked", {}, original)
    for extra in ("performance", "fan", "refresh_rate"):
        for (owner, option), wanted in OPTIONS.items():
            if owner == extra:
                choose(extra, option)
                check(report, f"{extra} set to {option} while docked", wanted, original)
        choose(extra, "match")
        check(report, f"{extra} back to Match Handheld", {}, original)

    choose("fan", "customize")
    choose("performance", "high")
    both = {**OPTIONS["performance", "high"], **OPTIONS["fan", "customize"]}
    check(report, "the fan keeps its choice when performance changes", both, original)
    choose("fan", "match")
    check(report, "the fan goes back on its own", OPTIONS["performance", "high"], original)
    choose("performance", "match")
    check(report, "performance goes back on its own", {}, original)
    fan_off(report, original)
    tv.undock(8)
    check(report, "nothing is left after undocking", {}, original)
    fan_speed(report, original)
    handheld_fan_off(report, original)


def fan_off(report, original):
    standard, high = OPTIONS["performance", "standard"], OPTIONS["performance", "high"]
    choose("performance", "standard")
    choose("fan", "off")
    check(report, "Fan Off with Standard performance", {**standard, "fan_mode": "0"}, original)
    choose("performance", "high")
    check(report, "leaving Standard gives the fan back its own mode", high, original)
    choose("performance", "match")
    check(report, "and performance goes back after it", {}, original)


def fan_speed(report, original):
    """A speed typed on the screen, then docked."""
    choose("fan", "customize")
    ui.reveal(ids.extra_number("fan"))
    # The number field is missing from the accessibility tree, so it is tapped at its row's right end.
    row = ui.find(ids.extra_number("fan"))
    ui.tap_at(row.bounds[2] - 90, row.centre[1], wait=2)
    device.sh("input keyevent 123; " + "input keyevent 67; " * 4)
    device.sh("input text 70; input keyevent ENTER")
    time.sleep(3)
    saved = state.saved("system_extra_numbers") or ""
    report.check("the typed fan speed is saved", saved == "fan=70", saved)
    tv.dock()
    check(report, "the typed fan speed is applied", {"fan_mode": "6", "fan_speed": "70"}, original)
    tv.undock(8)
    check(report, "the fan speed goes back", {}, original)
    choose("fan", "match")


def handheld_fan_off(report, original):
    """Match Handheld on a handheld whose own fan is off: a faster mode still needs it."""
    device.put_setting("system", "fan_mode", "0")
    off = {**original, "fan_mode": "0"}
    tv.dock()
    choose("performance", "high")
    check(report, "a fan that was off runs on Smart in High Performance",
          {**OPTIONS["performance", "high"], "fan_mode": "4"}, off)
    choose("fan", "sport")
    choose("fan", "match")
    check(report, "and again once its own choice is gone",
          {**OPTIONS["performance", "high"], "fan_mode": "4"}, off)
    choose("performance", "standard")
    check(report, "Standard lets it be off", OPTIONS["performance", "standard"], off)
    choose("performance", "match")
    tv.undock(8)
    check(report, "the fan is off again after undocking", {}, off)
    device.put_setting("system", "fan_mode", original["fan_mode"])
