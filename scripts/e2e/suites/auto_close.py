"""Auto-Close chosen in the app: add, switch off, switch on and remove, checked by docking."""

import time

import device
import ids
import state
import tv
import ui

ORDER = 60

EMULATORS = ("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold")


def open_tab():
    state.open_app()
    ui.tap_id(ids.rail("Emulators"), wait=2)


def saved(report, label, key, package, wanted):
    value = state.saved(key) or ""
    report.check(label, (package in value.split()) == wanted, f"{key} is {value!r}")


def offered_apps():
    """Every word in the add-app list, which only holds the rows near the ones showing. Ends at its top."""
    words, scrolls = [], 0
    while True:
        new = [word for word in ui.words(ids.DIALOG_ADD_APP) if word not in words]
        words += new
        if scrolls and not new:
            break
        ui.scroll(x=900)
        scrolls += 1
    ui.scroll(down=False, times=scrolls, x=900)
    return words


def start_app(package):
    device.sh(f"monkey -p {package} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1")
    time.sleep(6)
    return bool(device.pid(package))


def run(report):
    installed = device.sh("pm list packages")
    target = next((name for name in EMULATORS if f"package:{name}\n" in installed), None)
    if not target or device.pid(target):
        report.skip("Auto-Close", "needs PPSSPP installed and not running")
        return
    try:
        state.launch()
        open_tab()
        report.check("starts with nothing listed", not ui.has_id(ids.auto_close_app(target)),
                     str(ui.texts()[-8:]))
        ui.tap_id(ids.AUTO_CLOSE_ADD, wait=3)
        report.check("picker opens", ui.has_id(ids.DIALOG_ADD_APP), str(ui.texts()[-12:]))
        offered = offered_apps()
        for name in ("Settings", "ES-DE", "RP6 Dock Doctor", "Files"):
            report.check(f"picker does not offer {name}", name not in offered, str(offered))
        pick = ids.auto_close_pick(target)
        if not ui.reveal(pick, x=900):
            report.check("PPSSPP can be added", False, str(ui.texts()))
            return
        ui.tap_id(pick, wait=2)
        report.check("an added app offers Undo", "Undo" in ui.words(pick), str(ui.words(pick)))
        ui.tap_id(pick, wait=2)
        saved(report, "Undo takes it out again", "auto_close_app_names", target, False)
        ui.tap_id(pick, wait=2)
        ui.tap_id(ids.PICKER_DONE, wait=2)
        saved(report, "added app is listed", "auto_close_app_names", target, True)
        saved(report, "added app starts switched on", "hook_package_names", target, True)

        report.check("PPSSPP started", start_app(target))
        # With no controller on the way, the closed app is reopened after 10 seconds.
        tv.dock(15)
        report.check("docking closes it", not device.pid(target) or device.front() == target)
        report.check("the app on screen is reopened", device.front() == target, device.front())
        device.sh("input keyevent HOME")
        time.sleep(2)
        tv.undock(10)
        report.check("undocking closes it in the background", not device.pid(target))

        open_tab()
        row = ids.auto_close_app(target)
        ui.tap_id(row, wait=2)
        report.check("switching off asks what to do",
                     ui.has_id(ids.DIALOG_KEEP_OFF) and ui.has_id(ids.DIALOG_CONFIRM), str(ui.texts()[-8:]))
        ui.tap_id(ids.DIALOG_KEEP_OFF, wait=2)
        saved(report, "kept in the list", "auto_close_app_names", target, True)
        saved(report, "switched off", "hook_package_names", target, False)
        start_app(target)
        device.sh("input keyevent HOME")
        time.sleep(2)
        tv.dock(10)
        report.check("switched off: docking leaves it running", bool(device.pid(target)))
        tv.undock(10)
        report.check("switched off: undocking leaves it running", bool(device.pid(target)))
        device.sh(f"am force-stop {target}")

        open_tab()
        ui.tap_id(row, wait=2)
        saved(report, "switched on again", "hook_package_names", target, True)
        ui.tap_id(row, wait=2)
        ui.tap_id(ids.DIALOG_CONFIRM, wait=2)
        saved(report, "removed from the list", "auto_close_app_names", target, False)
        saved(report, "removed from the switched-on apps", "hook_package_names", target, False)
        start_app(target)
        device.sh("input keyevent HOME")
        time.sleep(2)
        tv.dock(10)
        report.check("removed: docking leaves it running", bool(device.pid(target)))
        tv.undock(8)
    finally:
        device.sh(f"am force-stop {target}")
