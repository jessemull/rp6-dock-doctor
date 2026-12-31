"""The Settings tab: notification switch, both delays, reports, Clear Logs and Licenses."""

import re
import time

import device
import ids
import pads
import state
import ui
from suites.navigation import step

ORDER = 80

FOLDER = "/sdcard/Download/Rp6DockDoctor"
# Stands in for a Bluetooth address, which no report may carry.
ADDRESS = "aa:bb:cc:dd:ee:ff"


class Remembered:
    name = "E2E Remembered Pad"
    id = f"045e:028e/bt/{ADDRESS}"


def press(id, wait=2):
    ui.reveal(id)
    ui.tap_id(id, wait=wait)


def files():
    return set(device.sh(f"ls {FOLDER} 2>/dev/null").split())


def delay(report, title, id, key, value):
    # The number field is missing from the accessibility tree, so it is tapped at its row's right end.
    ui.reveal(id)
    row = ui.find(id)
    ui.tap_at(row.bounds[2] - 90, row.centre[1], wait=2)
    device.sh("input keyevent 123; " + "input keyevent 67; " * 6)
    device.sh(f"input text {value}; input keyevent ENTER")
    time.sleep(3)
    report.check(f"{title}: saved", state.saved(key) == str(value), f"{key} is {state.saved(key)!r}")


def focus(id, steps=30):
    """Walks the D-pad from the tabs to a row, as a controller would."""
    # Right enters level with the tab's name, so go to the top before walking down.
    for name in ("RIGHT",) * 2 + ("UP",) * 12:
        step(name)
    for _ in range(steps):
        if id in step("DOWN")[1]:
            return True
    return False


def delay_by_controller(report):
    """Buttons only: no touch and no on-screen keyboard."""
    before = int(state.saved("connect_debounce_ms"))
    report.check("controller: the D-pad reaches the connect delay", focus(ids.CONNECT_DELAY))
    ui.key("DPAD_CENTER")
    ui.key("DPAD_RIGHT")
    ui.key("DPAD_RIGHT")
    report.check("controller: nothing is saved while the number changes",
                 state.saved("connect_debounce_ms") == str(before), state.saved("connect_debounce_ms"))
    ui.key("DPAD_CENTER", wait=2)
    report.check("controller: A saves the changed delay",
                 state.saved("connect_debounce_ms") == str(before + 100), state.saved("connect_debounce_ms"))
    ui.key("DPAD_CENTER")
    ui.key("DPAD_LEFT")
    ui.key("BACK", wait=2)
    report.check("controller: B keeps the saved delay and stays on Settings",
                 state.saved("connect_debounce_ms") == str(before + 100) and ui.has_id(ids.CONNECT_DELAY),
                 state.saved("connect_debounce_ms"))


def report_is_clean(report, label, text):
    report.check(f"{label}: has the app's version", "version" in text.lower(), text[:200])
    report.check(f"{label}: no full address",
                 not re.search(r"(?i)\b([0-9a-f]{2}:){5}[0-9a-f]{2}\b", text))


def notifications(report):
    press(ids.NOTIFICATIONS, wait=3)
    front = device.front()
    report.check("notification switch opens Android's settings", front == "com.android.settings", front)
    if front == "com.android.settings":
        device.sh("input keyevent BACK")
        time.sleep(2)


def reports(report):
    before = files()
    press(ids.SAVE_REPORT, wait=5)
    new = sorted(files() - before)
    report.check("Save Report writes one file to Downloads", len(new) == 1, str(new))
    for name in new:
        report_is_clean(report, "saved report", device.sh(f"cat {FOLDER}/{name}"))
        device.sh(f"rm {FOLDER}/{name}")
    press(ids.SHARE_REPORT, wait=5)
    front = device.front()
    report.check("Share Report opens the share sheet", front and front != device.PKG, front)
    state.open_app()
    ui.tap_id(ids.rail("Settings"), wait=2)


def logs(report):
    def size():
        return len(device.app_log())

    before = size()
    press(ids.CLEAR_LOGS)
    report.check("Clear Logs asks first", ui.has_id(ids.DIALOG_CLEAR_LOGS), str(ui.texts()[-6:]))
    ui.tap_id(ids.DIALOG_CANCEL, wait=2)
    report.check("Cancel keeps the log", size() >= before > 3, f"{before} then {size()}")
    press(ids.CLEAR_LOGS)
    ui.tap_id(ids.DIALOG_CONFIRM, wait=3)
    report.check("Clear empties the log", size() < 5 < before, f"{before} then {size()}")


def licenses(report):
    press(ids.LICENSES, wait=2.5)
    report.check("Licenses opens", ui.has_id(ids.LICENSES_PAGE) and not ui.has_id(ids.SHARE_REPORT),
                 str(ui.texts()[-6:]))
    ui.key("BACK", wait=2)
    report.check("Back returns to Settings", ui.reveal(ids.LICENSES) and not ui.has_id(ids.LICENSES_PAGE))


def run(report):
    had_folder = bool(device.sh(f"ls -d {FOLDER} 2>/dev/null").strip())
    state.launch([Remembered()])
    ui.tap_id(ids.rail("Settings"), wait=2)
    notifications(report)
    delay(report, "Wait After Connecting (ms)", ids.CONNECT_DELAY, "connect_debounce_ms", 1500)
    delay(report, "Wait After Disconnecting (ms)", ids.DISCONNECT_DELAY, "disconnect_debounce_ms", 2000)
    state.open_app()
    ui.tap_id(ids.rail("Settings"), wait=2)
    delay_by_controller(report)
    state.open_app()
    ui.tap_id(ids.rail("Settings"), wait=2)
    reports(report)
    logs(report)
    licenses(report)
    if not had_folder:
        device.sh(f"rmdir {FOLDER} 2>/dev/null")
