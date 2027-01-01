"""adb access to one handheld running the debug build."""

import os
import re
import subprocess
import time

PKG = os.environ.get("PKG", "com.jessemull.rp6dockdoctor.debug")
ACTIVITY = f"{PKG}/com.odininputmirror.MainActivity"
BUILT_IN = "Retroid Pocket Controller"


class Lost(Exception):
    """adb stopped answering; nothing else in the run can be trusted."""


def adb(*args, stdin=None, timeout=60, binary=False):
    try:
        done = subprocess.run(
            ["adb", *args], input=stdin, capture_output=True, timeout=timeout, text=not binary
        )
    except subprocess.TimeoutExpired as error:
        raise Lost(f"adb {args[0]} timed out") from error
    errors = done.stderr if isinstance(done.stderr, str) else done.stderr.decode(errors="replace")
    if re.search(r"no devices/emulators found|device offline|device '.*' not found", errors):
        raise Lost(errors.strip())
    return done.stdout


def sh(command, timeout=60):
    return adb("shell", command, timeout=timeout)


def run_as(command, timeout=60):
    return sh(f"run-as {PKG} sh -c {quote(command)}", timeout)


def quote(text):
    return "'" + text.replace("'", "'\\''") + "'"


def front():
    """The package of the resumed activity."""
    line = sh("dumpsys activity activities | grep -m1 topResumedActivity")
    match = re.search(r" u0 ([\w.]+)/", line)
    return match[1] if match else ""


def home():
    """The package Android goes to on Home, or an empty string when it cannot be read."""
    out = sh("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
    match = re.search(r"^([\w.]+)/", out, re.M)
    return match[1] if match else ""


def pid(package):
    return sh(f"pidof {package}").strip()


def setting(namespace, key):
    return sh(f"settings get {namespace} {key}").strip()


ZEN_MODES = {"1": "priority", "2": "none", "3": "alarms"}


def put_setting(namespace, key, value):
    if key == "zen_mode":
        # Android undoes a direct write to it. Going from total silence straight to another mode leaves
        # the ringer silent for good, so it is switched off first.
        sh(f"cmd notification set_dnd off; sleep 1; cmd notification set_dnd {ZEN_MODES.get(value, 'off')}")
    elif value in (None, "null"):
        sh(f"settings delete {namespace} {key}")
    else:
        sh(f"settings put {namespace} {key} {quote(value)}")


def app_log():
    return run_as("cat files/logs/app.log 2>/dev/null").splitlines()


def decision():
    """The supervisor's latest decision, for example Running or PadMode:Handheld."""
    for line in reversed(app_log()):
        if "Decision: " in line:
            return line.split("Decision: ", 1)[1].split("(")[0]
    return ""


def wait_for_decision(wanted, seconds):
    end = time.time() + seconds
    while time.time() < end:
        if decision() == wanted:
            return True
        time.sleep(1)
    return False


def input_nodes():
    """{/dev/input/eventN: device name} for every input device the kernel has."""
    found = {}
    for block in sh("cat /proc/bus/input/devices").split("\n\n"):
        name = re.search(r'N: Name="(.*)"', block)
        event = re.search(r"\b(event\d+)\b", block)
        if name and event:
            found["/dev/input/" + event[1]] = name[1]
    return found


def privileged(command):
    """Runs a command through the handheld's privileged service, using the debug build's receiver."""
    script = os.path.join(os.path.dirname(__file__), "..", "device-check.sh")
    done = subprocess.run(
        [script, "pserver", "read", "1", command], capture_output=True, text=True, timeout=90
    )
    if done.returncode:
        raise RuntimeError(f"privileged command failed: {done.stderr.strip()}")
    return done.stdout.strip()


def daemons():
    """Process ids of the running forwarding daemon."""
    return privileged("pidof input_mirror").split()


def outputs():
    """The pads and pointer the app has created."""
    return {name for name in input_nodes().values() if name.startswith(("Dock Pad", "RP6 Dock Doctor"))}
