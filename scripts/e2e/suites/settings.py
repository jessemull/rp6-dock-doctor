"""The Settings tab: notification switch, both delays, reports, Clear Logs and Licenses."""

import re
import time

import device
import pads
import state
import ui

ORDER = 80

FOLDER = "/sdcard/Download/Rp6DockDoctor"
# Stands in for a Bluetooth address, which no report may carry.
ADDRESS = "aa:bb:cc:dd:ee:ff"


class Remembered:
    name = "E2E Remembered Pad"
    id = f"045e:028e/bt/{ADDRESS}"


def reveal(label):
    for down in (True, False):
        for _ in range(4):
            if ui.has(label):
                return True
            ui.scroll(down)
    return ui.has(label)


def press(label, wait=2):
    """Taps the button on the row titled [label]."""
    reveal(label)
    found = ui.nodes()
    row = next(node for node in found if node.text == label)
    right = [node for node in found if node.text and node.centre[0] > 1500
             and abs(node.centre[1] - row.centre[1]) < 70]
    if not right:
        ui.scroll()
        return press(label, wait)
    ui.tap_at(*right[0].centre, wait=wait)


def files():
    return set(device.sh(f"ls {FOLDER} 2>/dev/null").split())


def delay(report, title, key, value):
    # The number field is missing from the accessibility tree, so it is tapped by position.
    reveal(title)
    row = next(node for node in ui.nodes() if node.text == title)
    ui.tap_at(1744, row.centre[1] + 20, wait=2)
    device.sh("input keyevent 123; " + "input keyevent 67; " * 6)
    device.sh(f"input text {value}; input keyevent ENTER")
    time.sleep(3)
    report.check(f"{title}: saved", state.saved(key) == str(value), f"{key} is {state.saved(key)!r}")


def report_is_clean(report, label, text):
    report.check(f"{label}: has the app's version", "version" in text.lower(), text[:200])
    report.check(f"{label}: no full address",
                 not re.search(r"(?i)\b([0-9a-f]{2}:){5}[0-9a-f]{2}\b", text))


def notifications(report):
    ui.tap("Show Status Notification", wait=3)
    front = device.front()
    report.check("notification switch opens Android's settings", front == "com.android.settings", front)
    if front == "com.android.settings":
        device.sh("input keyevent BACK")
        time.sleep(2)


def reports(report):
    before = files()
    press("Save Report", wait=5)
    new = sorted(files() - before)
    report.check("Save Report writes one file to Downloads", len(new) == 1, str(new))
    for name in new:
        report_is_clean(report, "saved report", device.sh(f"cat {FOLDER}/{name}"))
        device.sh(f"rm {FOLDER}/{name}")
    press("Share Report", wait=5)
    front = device.front()
    report.check("Share Report opens the share sheet", front and front != device.PKG, front)
    state.open_app()
    ui.tap("Settings", wait=2, index=0)


def logs(report):
    def size():
        return len(device.app_log())

    before = size()
    press("Clear Logs")
    report.check("Clear Logs asks first", ui.has("Clear Logs?"), str(ui.texts()[-6:]))
    ui.tap("Cancel", wait=2)
    report.check("Cancel keeps the log", size() >= before > 3, f"{before} then {size()}")
    press("Clear Logs")
    ui.tap("Clear", wait=3)
    report.check("Clear empties the log", size() < 5 < before, f"{before} then {size()}")


def licenses(report):
    reveal("Licenses")
    ui.tap("Licenses", wait=2.5)
    report.check("Licenses opens", ui.has("Back") and not ui.has("Share Report"), str(ui.texts()[-6:]))
    ui.key("BACK", wait=2)
    report.check("Back returns to Settings", reveal("Licenses") and not ui.has("Back"))


def run(report):
    had_folder = bool(device.sh(f"ls -d {FOLDER} 2>/dev/null").strip())
    state.launch([Remembered()])
    ui.tap("Settings", wait=2, index=0)
    notifications(report)
    delay(report, "Wait After Connecting (ms)", "connect_debounce_ms", 1500)
    delay(report, "Wait After Disconnecting (ms)", "disconnect_debounce_ms", 2000)
    state.open_app()
    ui.tap("Settings", wait=2, index=0)
    reports(report)
    logs(report)
    licenses(report)
    if not had_folder:
        device.sh(f"rmdir {FOLDER} 2>/dev/null")
