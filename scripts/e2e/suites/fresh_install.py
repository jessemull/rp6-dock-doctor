"""A newly installed app: the prompts, every Setup page and option, and each way out of it."""

import device
import pads
import state
import tv
import ui

ORDER = 30

PROMPTS = ("com.android.permissioncontroller", "com.google.android.permissioncontroller")
RETROID = "Use Retroid's Controls When Docked"


def shows(report, name, *expected, seconds=10):
    ui.wait_for(expected[0], seconds)
    seen = ui.texts()
    missing = [text for text in expected if not any(text in line for line in seen)]
    report.check(name, not missing, f"missing {missing} in {seen[:24]}")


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
    shows(report, "welcome page", "Welcome", "This Device Is Ready", "Options", "Gestures",
          "Controllers", "Skip", "Get Started")
    ui.key("BACK", wait=1.5)
    shows(report, "Back on Welcome asks before leaving", "Leave Setup?", "Stay", "Leave")
    ui.tap("Stay")
    shows(report, "Stay keeps Setup open", "Welcome", "Get Started")


def options(report):
    ui.tap("Get Started", wait=2)
    shows(report, "options page", "Options", "1 of 3", "Show Status Notification", "Not Allowed",
          "Turn On", RETROID, "Quick Settings Tile")

    ui.tap("Turn On", wait=3)
    front = device.front()
    report.check("Turn On opens Android's settings", front == "com.android.settings", front)
    device.sh(f"pm grant {device.PKG} android.permission.POST_NOTIFICATIONS")
    if front == "com.android.settings":
        device.sh("input keyevent BACK")
        ui.wait_for("1 of 3", 8)
    shows(report, "notifications shown as allowed on return", "Allowed", "Turn Off", "1 of 3")

    ui.tap(RETROID, wait=2)
    saved(report, "Retroid's controls saved on", "dock_controller", "BuiltIn")
    ui.tap(RETROID, wait=2)
    saved(report, "Retroid's controls saved off", "dock_controller", "External")

    for button, shown, added in (
        ("DO NOT ADD TILE", "The tile was not added.", False),
        ("ADD TILE", "The tile is in Quick Settings.", True),
    ):
        ui.tap("Add", wait=2.5)
        if not ui.has(button):
            report.check(f"tile prompt offers {button!r}", False, str(ui.texts()[:20]))
            device.sh("input keyevent BACK")
            continue
        ui.tap(button, wait=3)
        shows(report, f"tile prompt answered {button!r}", shown)
        tiles = device.setting("secure", "sysui_qs_tiles")
        report.check(f"tile {'present' if added else 'absent'} in Quick Settings",
                     (state.TILE.split("/")[1] in tiles) == added, tiles)


def gestures(report):
    ui.tap("Next", wait=2)
    shows(report, "gestures page", "Gestures", "2 of 3", "Home As Back", "Select + L1 Back", "Select + R1 Exit",
          "Virtual Mouse", "Back", "Next")
    for label, key, on in (("Home As Back", "home_as_back", False),
                           ("Select + L1 Back", "select_l1_back", True),
                           ("Select + R1 Exit", "combo_hold_kill_app", True),
                           ("Virtual Mouse", "virtual_mouse", False)):
        value = state.saved(key)
        report.check(f"{label} is {'on' if on else 'off'} on a new install",
                     value in (None, "true" if on else "false"), f"{key} is {value!r}")
        ui.tap(label, wait=1.5)
        saved(report, f"{label} saved {'off' if on else 'on'}", key, "false" if on else "true")


def controllers(report, pad):
    ui.tap("Next", wait=2)
    pad.on(5)
    shows(report, "controllers page", "Controllers", "3 of 3", "Connect Controllers", "Controller 1", "Done")
    ui.tap("Choose a controller…", wait=2, index=0)
    ui.tap(pad.name, wait=2.5)
    shows(report, "offers mapping after assigning", "Map Buttons?", "Map", "Not Now")
    ui.tap("Not Now", wait=2)
    saved(report, "controller saved as Player 1", "controller_slot_ids", pad.id)
    ui.tap("Back", wait=2)
    shows(report, "Back returns to Gestures", "2 of 3")
    ui.tap("Next", wait=2)
    shows(report, "assignment kept after Back", "3 of 3", pad.name)


def finish_and_review(report):
    ui.tap("Done", wait=3)
    shows(report, "Done lands on the Dock tab", "Ready to Dock")
    saved(report, "setup marked finished", "setup_completed", "true")
    saved(report, "Done turns the app on", "master_enabled", "true")

    ui.scroll(times=2)
    ui.tap("Setup", wait=2.5)
    shows(report, "reopened from the Dock tab", "Review Setup", "Cancel", "Get Started")
    ui.tap("Cancel")
    ui.tap("Stay")
    shows(report, "Stay keeps the review open", "Review Setup")
    ui.tap("Cancel")
    ui.tap("Leave", wait=2)
    shows(report, "Leave returns to the Dock tab", "Ready to Dock")


def skip(report):
    state.clear_app()
    answer_bluetooth(report, "ALLOW")
    ui.wait_for("Get Started", 15)
    ui.tap("Get Started", wait=2)
    ui.key("BACK", wait=1.5)
    shows(report, "Back on the first page returns to Welcome", "Welcome", "Get Started")
    ui.tap("Skip")
    ui.tap("Leave", wait=3)
    shows(report, "Skip lands on the Dock tab", "Undocked")
    saved(report, "skipping marks setup finished", "setup_completed", "true")
    report.check("skipping leaves the app on", state.saved("master_enabled") != "false")
    device.sh(f"am force-stop {device.PKG}")
    state.open_app()
    report.check("Setup stays closed after a restart",
                 not ui.has("Get Started") and ui.has("Undocked"), str(ui.texts()[:12]))


def docked_first_run(report, pad):
    tv.dock()
    state.clear_app()
    answer_bluetooth(report, "ALLOW")
    shows(report, "first start while docked", "Welcome", "This Device Is Ready", seconds=15)
    pad.on(5)
    ui.tap("Get Started", wait=2)
    ui.tap("Next", wait=2)
    ui.tap("Next", wait=2)
    ui.tap("Choose a controller…", wait=2, index=0)
    ui.tap(pad.name, wait=2.5)
    ui.tap("Not Now", wait=2)
    ui.tap("Done", wait=4)
    shows(report, "Done while docked starts playing", "Playing With Your Controller", seconds=20)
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
