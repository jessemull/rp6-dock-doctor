"""Backing up the handheld before a run, putting it back after, and seeding test settings."""

import json
import pathlib
import tarfile
import time
from xml.etree import ElementTree
from xml.sax.saxutils import escape, quoteattr

import device
import pads
import tv

ROOT = pathlib.Path(__file__).resolve().parent
OUT = ROOT / ".out"
BACKUP = OUT / "backup"
PENDING = BACKUP / "state.json"
APK = ROOT.parents[1] / "android/app/build/outputs/apk/debug/app-debug.apk"

SETTINGS = [
    ("system", "accelerometer_rotation"), ("system", "user_rotation"),
    ("system", "screen_off_timeout"), ("system", "font_scale"),
    ("global", "stay_on_while_plugged_in"), ("global", "zen_mode"),
    # What the extras change. The firmware sets the fan when performance changes, so the fan is last.
    ("system", "performance_mode"), ("system", "min_refresh_rate"), ("system", "peak_refresh_rate"),
    ("system", "is_charging_separation"), ("system", "joystick_light_enabled"), ("system", "vibrate_on"),
    ("system", "fan_speed"), ("system", "fan_mode"),
]
PERMISSIONS = ["android.permission.POST_NOTIFICATIONS", "android.permission.BLUETOOTH_CONNECT"]
TILE = f"{device.PKG}/com.odininputmirror.Rp6DockDoctorTileService"

# A finished setup with no controllers. Home As Back starts on here, unlike on a new install.
DEFAULTS = {
    "schema_version": 3,
    "setup_completed": True,
    "master_enabled": True,
    "dock_controller": "External",
    "home_as_back": True,
    "select_l1_back": True,
    "select_r1_home": True,
    "virtual_mouse": False,
    "system_extras_enabled": False,
    "enabled_system_extra_ids": [],
    "system_extra_choices": [],
    "system_extra_numbers": [],
    "auto_close_app_names": [],
    "hook_package_names": [],
}


def installed():
    return f"package:{device.PKG}" in device.sh("pm list packages").split()


def granted(permission):
    out = device.sh(f"dumpsys package {device.PKG}")
    return f"{permission}: granted=true" in out


def snapshot():
    if PENDING.exists():
        raise SystemExit("A previous run did not finish. Run: python3 scripts/e2e/run.py restore")
    BACKUP.mkdir(parents=True, exist_ok=True)
    data = device.adb(
        "exec-out", "run-as", device.PKG, "tar", "-c", "shared_prefs", "files", binary=True
    )
    if len(data) < 1024:
        raise SystemExit("Could not read the app's data. Is the debug build installed?")
    (BACKUP / "app.tar").write_bytes(data)
    PENDING.write_text(json.dumps({
        "settings": [[ns, key, device.setting(ns, key)] for ns, key in SETTINGS],
        "permissions": {name: granted(name) for name in PERMISSIONS},
        "tile": TILE.split("/")[1] in device.setting("secure", "sysui_qs_tiles"),
    }, indent=1))


def put_settings(rows):
    """Writes each setting that differs, in order."""
    for namespace, key, value in rows:
        if device.setting(namespace, key) == value:
            continue
        device.put_setting(namespace, key, value)
        if key == "performance_mode":
            time.sleep(1)


def reset():
    """What every suite starts from, whatever ran before it: undocked, the permissions granted, the
    test settings ([DEFAULTS], a finished setup), and the handheld's settings as they were before
    the run."""
    saved_state = json.loads(PENDING.read_text())
    pads.all_off()
    tv.wake(1)
    tv.undock(3)
    for name in PERMISSIONS:
        device.sh(f"pm grant {device.PKG} {name}")
    write_prefs()
    # The runner holds the screen on for the whole run.
    put_settings([row for row in saved_state["settings"] if row[1] != "stay_on_while_plugged_in"])


def restore():
    """Puts the handheld back as [snapshot] found it. Safe to repeat."""
    if not PENDING.exists():
        print("Nothing to restore.")
        return
    saved_state = json.loads(PENDING.read_text())
    pads.all_off()
    tv.wake(1)
    tv.undock(4)
    if not installed():
        device.adb("install", "-r", str(APK), timeout=180)
    for name, was in saved_state["permissions"].items():
        device.sh(f"pm {'grant' if was else 'revoke'} {device.PKG} {name}")
    # The first start creates the data folders that a cleared or reinstalled app lacks.
    device.sh(f"am start -n {device.ACTIVITY}")
    time.sleep(4)
    archive = (BACKUP / "app.tar").read_bytes()
    with tarfile.open(BACKUP / "app.tar") as tar:
        settings = tar.extractfile("shared_prefs/input_mirror.xml").read()
    replace_data(
        lambda: device.adb(
            "exec-in", "run-as", device.PKG, "tar", "-x", stdin=archive, binary=True
        ),
        settings,
    )
    put_settings(saved_state["settings"])
    if saved_state["tile"] and TILE.split("/")[1] not in device.setting("secure", "sysui_qs_tiles"):
        device.sh(f"cmd statusbar add-tile {TILE}")
    elif not saved_state["tile"]:
        device.sh(f"cmd statusbar remove-tile {TILE}")
    device.sh(f"am start -n {device.ACTIVITY}")
    PENDING.replace(BACKUP / "last-state.json")
    print("Handheld restored.")


def prefs_xml(values):
    lines = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", "<map>"]
    for name, value in values.items():
        key = quoteattr(name)
        if isinstance(value, bool):
            lines.append(f'    <boolean name={key} value="{str(value).lower()}" />')
        elif isinstance(value, int):
            tag = "long" if name.endswith(("_ms", "generation")) else "int"
            lines.append(f'    <{tag} name={key} value="{value}" />')
        else:
            text = "\n".join(value) if isinstance(value, list) else value
            lines.append(f"    <string name={key}>{escape(text)}</string>")
    return "\n".join(lines + ["</map>", ""])


def write_prefs(slots=(), **values):
    """Replaces the app's settings. [slots] are the controllers for Player 1 to 4."""
    merged = dict(DEFAULTS, **values)
    seats = (list(slots) + [None] * 4)[:4]
    merged["controller_slot_ids"] = [pad.id if pad else "" for pad in seats]
    merged["controller_slot_names"] = [pad.name if pad else "" for pad in seats]
    wanted = prefs_xml(merged).encode()
    replace_data(
        lambda: device.adb(
            "exec-in", f"run-as {device.PKG} sh -c 'cat > shared_prefs/input_mirror.xml'",
            stdin=wanted, binary=True,
        ),
        wanted,
    )


def replace_data(write, expected):
    """Writes the app's settings while it is stopped, and checks that they stuck.

    The system can restart the app at any moment (it binds the tile), and a freshly started
    process writes its own settings, so each attempt is read back and repeated if needed.
    """
    for _ in range(5):
        device.sh(f"am force-stop {device.PKG}")
        device.run_as("mkdir -p shared_prefs; chmod -R u+rwX shared_prefs files; rm -f shared_prefs/*")
        write()
        device.sh(f"am force-stop {device.PKG}")
        written = device.adb(
            "exec-out", "run-as", device.PKG, "cat", "shared_prefs/input_mirror.xml", binary=True
        )
        if written == expected:
            return
        time.sleep(1)
    raise RuntimeError("the app's settings could not be written")


def clear_app(wait=5):
    """Leaves the app as newly installed: no settings and no permissions."""
    device.sh(f"pm clear {device.PKG}")
    open_app(wait)


def saved(name, file="input_mirror"):
    """One saved setting as text, or None when the app has not written it."""
    xml = device.run_as(f"cat shared_prefs/{file}.xml 2>/dev/null")
    if not xml.startswith("<?xml"):
        return None
    for element in ElementTree.fromstring(xml):
        if element.get("name") == name:
            return element.get("value", element.text or "")
    return None


def open_app(wait=4):
    device.sh("input keyevent HOME")
    time.sleep(1)
    device.sh(f"am start -f 0x10008000 -n {device.ACTIVITY}")
    time.sleep(wait)


def launch(slots=(), **values):
    """Starts the app fresh with these settings."""
    write_prefs(slots, **values)
    open_app()
