"""Failures, faked: a dead or frozen daemon, bad saved files, refused permissions, a failed start."""

import time

import device
import ids
import pads
import state
import tv
import ui
from suites.edge_cases import alive, idle, playing, quiet, start, stop

ORDER = 120
SECONDS = 2400

BASELINES = "files/system_extras_baselines.json"
NOTIFY = "android.permission.POST_NOTIFICATIONS"
BLUETOOTH = "android.permission.BLUETOOTH_CONNECT"


def notices():
    """The titles and texts of this app's notifications."""
    dump = device.sh("dumpsys notification --noredact")
    found = []
    for record in dump.split("NotificationRecord(")[1:]:
        if f"pkg={device.PKG} " in record:
            found += [line.strip() for line in record.splitlines()
                      if "android.title=" in line or "android.text=" in line]
    return " | ".join(found)


def dead_daemon(report):
    pad = pads.Pad("E2E Err One")
    start([pad])
    playing(report, "before killing the daemon", pad)
    old = device.daemons()
    device.privileged(f"kill -9 {' '.join(old)}")
    time.sleep(15)
    new = device.daemons()
    report.check("killed daemon: a new one starts", bool(new) and new != old, f"{old} then {new}")
    playing(report, "killed daemon", pad)
    stop()
    idle(report, "killed daemon, after undock")


def frozen_daemon(report):
    pad = pads.Pad("E2E Err One")
    start([pad])
    playing(report, "before freezing the daemon", pad)
    old = device.daemons()
    mark = len(device.app_log())
    device.privileged(f"kill -STOP {' '.join(old)}")
    try:
        for second in range(0, 90, 5):
            time.sleep(3)
            new = device.daemons()
            if new and not set(old) & set(new):
                break
        print(f"   frozen daemon: {old} then {new} after about {second} s", flush=True)
        for line in device.app_log()[mark:][:30]:
            print(f"   log {line[:220]}", flush=True)
        report.check("frozen daemon: replaced", bool(new) and not set(old) & set(new), f"{old} then {new}")
        playing(report, "frozen daemon", pad)
    finally:
        device.privileged(f"kill -CONT {' '.join(old)} 2>/dev/null; true")
    stop()
    idle(report, "frozen daemon, after undock")


def failed_start(report):
    pad, dummy = pads.Pad("E2E Err One"), pads.Pad("E2E First")
    state.launch([pad], **quiet())
    # A folder where the daemon should be installed makes every start fail.
    device.run_as("mkdir -p files/bin; rm -rf files/bin/input_mirror; mkdir -p files/bin/input_mirror/block")
    try:
        tv.dock()
        dummy.on(3)
        pad.on(15)
        state.open_app()
        shown = ui.wait_for_id(ids.detail("forwarding", "dock_detail_start_failed"), 20)
        report.check("failed start: the Dock tab says so", shown, str(ui.texts()[:16]))
        seen = notices()
        report.check("failed start: the notification says so",
                     "Could not start" in seen or "error" in seen.lower(), seen)
        alive(report, "failed start")
    finally:
        device.run_as("rm -rf files/bin/input_mirror")
    playing(report, "once the cause is gone", pad, seconds=60)
    stop()


def plant(text):
    device.sh(f"am force-stop {device.PKG}")
    device.run_as(f"mkdir -p files; printf %s {device.quote(text)} > {BASELINES}")


def bad_baselines(report):
    extras = dict(system_extras_enabled=True, enabled_system_extra_ids=["tv_landscape"])
    device.put_setting("system", "accelerometer_rotation", "1")
    for label, text, words in (
        ("newer saved extras", '{"version":99,"extras":{}}', "newer version"),
        ("unreadable saved extras", "{not json", "could not be read"),
    ):
        pad = pads.Pad("E2E Err One")
        state.write_prefs([pad], **quiet(**extras))
        plant(text)
        state.open_app()
        tv.dock()
        pads.Pad("E2E First").on(3)
        pad.on(8)
        playing(report, label, pad)
        report.check(f"{label}: told in a notification", words in notices(), notices())
        rotate = device.setting("system", "accelerometer_rotation")
        if "newer" in label:
            report.check(f"{label}: extras stay off", rotate == "1", rotate)
            report.check(f"{label}: the file is left alone", device.run_as(f"cat {BASELINES}").strip() == text)
        else:
            kept = device.run_as("ls files")
            report.check(f"{label}: the bad file is kept aside",
                         any(n.startswith("system_extras_baselines.json.") for n in kept.split()), kept)
        alive(report, label)
        stop()
        device.put_setting("system", "accelerometer_rotation", "1")
        device.run_as("rm -f files/system_extras_baselines.json*")


def newer_settings(report):
    pad, dummy = pads.Pad("E2E Err One"), pads.Pad("E2E First")
    state.launch([pad], schema_version=99)
    report.check("newer settings: a dialog explains", ui.wait_for_id(ids.DIALOG_SETTINGS_TOO_NEW, 10),
                 str(ui.texts()[:8]))
    tv.dock()
    dummy.on(3)
    pad.on(8)
    report.check("newer settings: no forwarding", not device.daemons(), str(device.daemons()))
    report.check("newer settings: not overwritten", state.saved("schema_version") == "99",
                 str(state.saved("schema_version")))
    offered = ui.has_id(ids.DIALOG_CONFIRM)
    report.check("newer settings: a reset is offered", offered, str(ui.texts()))
    if offered:
        ui.tap_id(ids.DIALOG_CONFIRM, wait=6)
        report.check("newer settings: reset leaves a usable app",
                     not ui.has_id(ids.DIALOG_SETTINGS_TOO_NEW) and state.saved("schema_version") != "99",
                     str(ui.texts()[:8]))
    stop()


def damaged_settings(report):
    device.sh(f"am force-stop {device.PKG}")
    device.adb("exec-in", f"run-as {device.PKG} sh -c 'cat > shared_prefs/input_mirror.xml'",
               stdin=b"<map><broken", binary=True)
    state.open_app(8)
    alive(report, "damaged settings file")
    report.check("damaged settings file: the app opens", device.front() == device.PKG and bool(ui.texts()),
                 device.front())
    print(f"   damaged settings show: {ui.texts()[:8]}", flush=True)


def unsaveable_settings(report):
    state.launch()
    device.run_as("chmod 500 shared_prefs")
    try:
        ui.tap_id(ids.MASTER, wait=0.5)
        # Read at once: the message leaves the screen after a few seconds.
        message = [text for text in ui.texts() if "ould not" in text]
        alive(report, "settings that cannot be saved")
        report.check("settings that cannot be saved: the app says so", bool(message),
                     f"headline {ui.texts()[:6]}, saved master_enabled={state.saved('master_enabled')}")
    finally:
        device.run_as("chmod 771 shared_prefs")


def refused_permissions(report):
    for name in (NOTIFY, BLUETOOTH):
        device.sh(f"pm revoke {device.PKG} {name}")
    try:
        _refused(report)
    finally:
        for name in (NOTIFY, BLUETOOTH):
            device.sh(f"pm grant {device.PKG} {name}")


def decline():
    """Answers the Bluetooth prompt the app shows while the permission is missing."""
    if ui.wait_for("DON’T ALLOW", 6):
        ui.tap("DON’T ALLOW", wait=2, packages=("com.android.permissioncontroller",
                                               "com.google.android.permissioncontroller"))


def _refused(report):
    pad = pads.Pad("E2E Err One")
    start([pad])
    decline()
    playing(report, "both permissions refused", pad)
    state.open_app()
    decline()
    ui.tap_id(ids.rail("Settings"), wait=2)
    alive(report, "both permissions refused, Settings")
    stop()


def starting_up(report):
    """What the Dock tab says while forwarding is on its way."""
    pad, dummy = pads.Pad("E2E Err One"), pads.Pad("E2E First")
    state.launch([pad], **quiet(connect_debounce_ms=5000))
    tv.dock()
    dummy.on(3)
    pad.on(0)
    seen = []
    for _ in range(12):
        headline = ui.state(ids.HEADLINE)
        if headline and headline not in seen:
            seen.append(headline)
        if headline == "dock_overall_playing":
            break
    problems = [name for name in seen if "problem" in name or "not_found" in name]
    report.check("while starting: no problem is shown", not problems, str(seen))
    report.check("while starting: ends up playing",
                 ui.wait_for_id(ids.headline("dock_overall_playing"), 20), str(seen))
    print(f"   seen: {seen}", flush=True)
    stop()


def run(report):
    for name in (NOTIFY, BLUETOOTH):
        device.sh(f"pm grant {device.PKG} {name}")
    for part in (dead_daemon, frozen_daemon, failed_start, bad_baselines, newer_settings, damaged_settings,
                 unsaveable_settings, refused_permissions, starting_up):
        print(f"   {part.__name__}", flush=True)
        try:
            part(report)
        except device.Lost:
            raise
        except Exception as error:
            report.check(f"{part.__name__} ran to the end", False, repr(error))
            stop()
    device.run_as("rm -f files/system_extras_baselines.json*; chmod 771 shared_prefs; true")
