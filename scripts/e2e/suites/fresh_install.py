"""A newly installed app: the prompts, every Setup page and option, and each way out of it."""

import device
import ids
import pads
import state
import tv
import ui

ORDER = 30

PROMPTS = ("com.android.permissioncontroller", "com.google.android.permissioncontroller")


def shows(report, name, *expected, seconds=10):
    ui.wait_for_id(expected[0], seconds)
    missing = [id for id in expected if not ui.has_id(id)]
    report.check(name, not missing, f"missing {missing} in {ui.ids_shown()} {ui.texts()[:24]}")


def saved(report, name, key, wanted):
    value = state.saved(key)
    report.check(name, value is not None and wanted in value, f"{key} is {value!r}")


def answer_bluetooth(report, label):
    ui.wait_for(label, 8)
    front = device.front()
    report.check("asks for Bluetooth on first start", front in PROMPTS, f"in front: {front}")
    if front in PROMPTS:
        ui.tap(label, wait=2, packages=PROMPTS)


def welcome(report):
    state.clear_app()
    answer_bluetooth(report, "DON’T ALLOW")
    report.check("a refused Bluetooth prompt is logged",
                 any("BLUETOOTH_CONNECT denied" in line for line in device.app_log()))
    shows(report, "welcome page", ids.wizard_step(0), ids.WIZARD_DEVICE + "Available", ids.WIZARD_LEAVE,
          ids.WIZARD_NEXT)
    ui.key("BACK", wait=1.5)
    shows(report, "Back on Welcome asks before leaving", ids.DIALOG_LEAVE_SETUP, ids.DIALOG_CANCEL,
          ids.DIALOG_CONFIRM)
    ui.tap_id(ids.DIALOG_CANCEL)
    shows(report, "Stay keeps Setup open", ids.wizard_step(0), ids.WIZARD_NEXT)


def options(report):
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    shows(report, "options page", ids.wizard_step(1), ids.WIZARD_NOTIFICATIONS_STATE + "NotGranted",
          ids.WIZARD_NOTIFICATIONS, ids.RETROID_CONTROLS, ids.ADD_TILE)

    ui.tap_id(ids.WIZARD_NOTIFICATIONS, wait=3)
    front = device.front()
    report.check("Turn On opens Android's settings", front == "com.android.settings", front)
    device.sh(f"pm grant {device.PKG} android.permission.POST_NOTIFICATIONS")
    if front == "com.android.settings":
        device.sh("input keyevent BACK")
        ui.wait_for_id(ids.wizard_step(1), 8)
    shows(report, "notifications shown as allowed on return", ids.WIZARD_NOTIFICATIONS_STATE + "Allowed",
          ids.wizard_step(1))

    ui.tap_id(ids.RETROID_CONTROLS, wait=2)
    saved(report, "Retroid's controls saved on", "dock_controller", "BuiltIn")
    ui.tap_id(ids.RETROID_CONTROLS, wait=2)
    saved(report, "Retroid's controls saved off", "dock_controller", "External")

    for button, shown, added in (
        ("DO NOT ADD TILE", "The tile was not added.", False),
        ("ADD TILE", "The tile is in Quick Settings.", True),
    ):
        ui.tap_id(ids.ADD_TILE, wait=2.5)
        if not ui.has(button):
            report.check(f"tile prompt offers {button!r}", False, str(ui.texts()[:20]))
            device.sh("input keyevent BACK")
            continue
        ui.tap(button, wait=3)
        # The answer's own words are what is being checked.
        report.check(f"tile prompt answered {button!r}",
                     ui.wait_for(shown, 10), str(ui.texts()[:24]))
        tiles = device.setting("secure", "sysui_qs_tiles")
        report.check(f"tile {'present' if added else 'absent'} in Quick Settings",
                     (state.TILE.split("/")[1] in tiles) == added, tiles)


def gestures(report):
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    shows(report, "gestures page", ids.wizard_step(2), ids.GESTURE_HOME_AS_BACK, ids.GESTURE_SELECT_L1,
          ids.GESTURE_SELECT_R1, ids.GESTURE_VIRTUAL_MOUSE, ids.WIZARD_BACK, ids.WIZARD_NEXT)
    for label, id, key, on in (("Home As Back", ids.GESTURE_HOME_AS_BACK, "home_as_back", False),
                               ("Select + L1 Back", ids.GESTURE_SELECT_L1, "select_l1_back", True),
                               ("Select + R1 Exit", ids.GESTURE_SELECT_R1, "combo_hold_kill_app", True),
                               ("Virtual Mouse", ids.GESTURE_VIRTUAL_MOUSE, "virtual_mouse", False)):
        value = state.saved(key)
        report.check(f"{label} is {'on' if on else 'off'} on a new install",
                     value in (None, "true" if on else "false"), f"{key} is {value!r}")
        ui.tap_id(id, wait=1.5)
        saved(report, f"{label} saved {'off' if on else 'on'}", key, "false" if on else "true")


def controllers(report, pad):
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    pad.on(5)
    shows(report, "controllers page", ids.wizard_step(3), ids.BLUETOOTH, ids.slot(1), ids.WIZARD_DONE)
    ui.tap_id(ids.slot(1, "select"), wait=2)
    ui.tap(pad.name, wait=2.5)
    shows(report, "offers mapping after assigning", ids.DIALOG_MAP_BUTTONS, ids.DIALOG_CONFIRM,
          ids.DIALOG_CANCEL)
    ui.tap_id(ids.DIALOG_CANCEL, wait=2)
    saved(report, "controller saved as Player 1", "controller_slot_ids", pad.id)
    ui.tap_id(ids.WIZARD_BACK, wait=2)
    shows(report, "Back returns to Gestures", ids.wizard_step(2))
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    shows(report, "assignment kept after Back", ids.wizard_step(3))
    report.check("assignment shown after Back", pad.name in ui.words(ids.slot(1, "select")),
                 str(ui.words(ids.slot(1, "select"))))


def finish_and_review(report):
    ui.tap_id(ids.WIZARD_DONE, wait=3)
    shows(report, "Done lands on the Dock tab", ids.headline("dock_overall_ready"))
    saved(report, "setup marked finished", "setup_completed", "true")
    saved(report, "Done turns the app on", "master_enabled", "true")

    ui.reveal(ids.OPEN_SETUP)
    ui.tap_id(ids.OPEN_SETUP, wait=2.5)
    shows(report, "reopened from the Dock tab", ids.wizard_step(0), ids.WIZARD_LEAVE, ids.WIZARD_NEXT)
    ui.tap_id(ids.WIZARD_LEAVE)
    ui.tap_id(ids.DIALOG_CANCEL)
    shows(report, "Stay keeps the review open", ids.wizard_step(0))
    ui.tap_id(ids.WIZARD_LEAVE)
    ui.tap_id(ids.DIALOG_CONFIRM, wait=2)
    shows(report, "Leave returns to the Dock tab", ids.headline("dock_overall_ready"))


def skip(report):
    state.clear_app()
    answer_bluetooth(report, "ALLOW")
    ui.wait_for_id(ids.WIZARD_NEXT, 15)
    ui.tap_id(ids.WIZARD_NEXT, wait=2)
    ui.key("BACK", wait=1.5)
    shows(report, "Back on the first page returns to Welcome", ids.wizard_step(0), ids.WIZARD_NEXT)
    ui.tap_id(ids.WIZARD_LEAVE)
    ui.tap_id(ids.DIALOG_CONFIRM, wait=3)
    undocked = ids.value("display", "dock_undocked")
    shows(report, "Skip lands on the Dock tab", undocked)
    saved(report, "skipping marks setup finished", "setup_completed", "true")
    report.check("skipping leaves the app on", state.saved("master_enabled") != "false")
    device.sh(f"am force-stop {device.PKG}")
    state.open_app()
    report.check("Setup stays closed after a restart",
                 not ui.has_id(ids.WIZARD_NEXT) and ui.has_id(undocked), str(ui.texts()[:12]))


def docked_first_run(report, pad):
    tv.dock()
    state.clear_app()
    answer_bluetooth(report, "ALLOW")
    shows(report, "first start while docked", ids.wizard_step(0), ids.WIZARD_DEVICE + "Available", seconds=15)
    pad.on(5)
    for _ in range(3):
        ui.tap_id(ids.WIZARD_NEXT, wait=2)
    ui.tap_id(ids.slot(1, "select"), wait=2)
    ui.tap(pad.name, wait=2.5)
    ui.tap_id(ids.DIALOG_CANCEL, wait=2)
    ui.tap_id(ids.WIZARD_DONE, wait=4)
    shows(report, "Done while docked starts playing", ids.headline("dock_overall_playing"), seconds=20)
    pad.off()
    tv.undock()


def run(report):
    device.sh(f"cmd statusbar remove-tile {state.TILE}")
    pad = pads.Pad("E2E Setup Pad")
    welcome(report)
    options(report)
    gestures(report)
    controllers(report, pad)
    finish_and_review(report)
    pad.off()
    skip(report)
    docked_first_run(report, pad)
