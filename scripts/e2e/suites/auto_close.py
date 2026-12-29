"""Auto-Close chosen in the app: add, switch off, switch on and remove, checked by docking."""

import time

import device
import state
import tv
import ui

ORDER = 60

EMULATORS = ("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold")


def open_tab():
    state.open_app()
    ui.tap("Auto-Close", wait=2, index=0)


def saved(report, label, key, package, wanted):
    value = state.saved(key) or ""
    report.check(label, (package in value.split()) == wanted, f"{key} is {value!r}")


def row_button(name, button):
    """Taps [button] on the picker row that shows [name]."""
    found = ui.nodes()
    row = next((node for node in found if node.text == name), None)
    if not row:
        return False
    near = [node for node in found if node.text == button and abs(node.centre[1] - row.centre[1]) < 40]
    if near:
        ui.tap_at(*near[0].centre, wait=2)
    return bool(near)


def find_row(name):
    for _ in range(6):
        if ui.has(name):
            return True
        ui.scroll(x=900)
    return False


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
        report.check("starts with nothing listed", not ui.has("PPSSPP"), str(ui.texts()[-8:]))
        ui.tap("Add", wait=3)
        report.check("picker opens", ui.has("Add an App"), str(ui.texts()[-12:]))
        offered = ui.texts()
        for name in ("Settings", "ES-DE", "RP6 Dock Doctor", "Files"):
            report.check(f"picker does not offer {name}",
                         offered.count(name) == (1 if name in offered[:14] else 0), str(offered))
        if not find_row("PPSSPP") or not row_button("PPSSPP", "Add"):
            report.check("PPSSPP can be added", False, str(ui.texts()))
            return
        report.check("an added app offers Undo", ui.has("Undo"), str(ui.texts()[-12:]))
        row_button("PPSSPP", "Undo")
        saved(report, "Undo takes it out again", "auto_close_app_names", target, False)
        row_button("PPSSPP", "Add")
        ui.tap("Done", wait=2)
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
        ui.tap("PPSSPP", wait=2)
        report.check("switching off asks what to do", ui.has("Keep It Off") and ui.has("Remove"),
                     str(ui.texts()[-8:]))
        ui.tap("Keep It Off", wait=2)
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
        ui.tap("PPSSPP", wait=2)
        saved(report, "switched on again", "hook_package_names", target, True)
        ui.tap("PPSSPP", wait=2)
        ui.tap("Remove", wait=2)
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
