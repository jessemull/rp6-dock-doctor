"""Virtual controllers made with Android's uinput command, and what reaches the other side."""

import json
import re
import subprocess
import threading
import time

import device

BUTTONS = {
    "south": 304, "east": 305, "north": 307, "west": 308, "l1": 310, "r1": 311,
    "l2": 312, "r2": 313, "select": 314, "start": 315, "mode": 316, "l3": 317, "r3": 318,
}
LX, LY, LT, RX, RY, RT, HAT_X, HAT_Y = 0, 1, 2, 3, 4, 5, 16, 17

# (vendor, product) pairs the bundled controller database knows.
XBOX = (0x045E, 0x028E)
DS4 = (0x054C, 0x09CC)
SWITCH = (0x057E, 0x2009)
UNKNOWN = (0x1A2B, 0x0001)


class Pad:
    live = []
    # Returns False when a press could land somewhere it should not. Set by the runner.
    allowed = staticmethod(lambda: True)

    def __init__(self, name, identity=XBOX, keys=None, axes=None):
        self.name = name
        self.vendor, self.product = identity
        self.keys = keys or sorted(
            code for label, code in BUTTONS.items() if label not in ("l2", "r2")
        )
        self.axes = axes or (LX, LY, LT, RX, RY, RT, HAT_X, HAT_Y)
        self.process = None

    @property
    def id(self):
        return f"{self.vendor:04x}:{self.product:04x}/name/{self.name.lower()}"

    def on(self, wait=8):
        axes = [(code, *self.range(code)) for code in self.axes]
        self.process = subprocess.Popen(
            ["adb", "shell", "uinput", "-"],
            stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, text=True,
        )
        self._send({
            "id": 1, "command": "register", "name": self.name, "vid": self.vendor,
            "pid": self.product, "bus": "usb",
            "configuration": [
                {"type": 100, "data": [1, 3]},
                {"type": 101, "data": self.keys},
                {"type": 103, "data": [code for code, _, _ in axes]},
            ],
            "abs_info": [
                {"code": code, "info": {"value": 0, "minimum": low, "maximum": high,
                                        "fuzz": 0, "flat": 0, "resolution": 0}}
                for code, low, high in axes
            ],
        })
        Pad.live.append(self)
        time.sleep(wait)
        return self

    def range(self, code):
        if code in (HAT_X, HAT_Y):
            return -1, 1
        return (0, 255) if code in self.triggers else (-32768, 32767)

    triggers = (LT, RT)

    def off(self, wait=6):
        if not self.process:
            return
        try:
            self.process.stdin.close()
            self.process.terminate()
            self.process.wait(timeout=10)
        except (OSError, subprocess.TimeoutExpired):
            self.process.kill()
        self.process = None
        Pad.live.remove(self)
        time.sleep(wait)

    def _send(self, message):
        try:
            self.process.stdin.write(json.dumps(message) + "\n")
            self.process.stdin.flush()
        except (OSError, ValueError) as error:
            raise device.Lost("the virtual controller's adb session ended") from error

    def event(self, kind, code, value):
        if value and not Pad.allowed():
            raise RuntimeError("refusing to press: an unexpected screen is in front")
        self._send({"id": 1, "command": "inject", "events": [kind, code, value, 0, 0, 0]})

    def press(self, button, hold=0.15, wait=0.8):
        code = BUTTONS[button]
        self.event(1, code, 1)
        time.sleep(hold)
        self.event(1, code, 0)
        time.sleep(wait)

    def axis(self, code, value, hold=0.2, wait=0.4):
        self.event(3, code, value)
        time.sleep(hold)
        self.event(3, code, 0)
        time.sleep(wait)

    def hat(self, direction, wait=0.4):
        code, value = {"up": (HAT_Y, -1), "down": (HAT_Y, 1),
                       "left": (HAT_X, -1), "right": (HAT_X, 1)}[direction]
        self.axis(code, value, 0.15, wait)


def all_off():
    for pad in list(Pad.live):
        pad.off(wait=0)


def watch(action, seconds=4):
    """Events every input device emits while [action] runs, as (device name, type, code, value)."""
    listener = subprocess.Popen(
        ["adb", "shell", f"timeout {seconds} getevent -q"], stdout=subprocess.PIPE, text=True
    )
    time.sleep(1.5)
    action()
    output = listener.communicate(timeout=seconds + 30)[0]
    names = device.input_nodes()
    events = []
    for line in output.splitlines():
        match = re.match(r"(/dev/input/event\d+): (\w{4}) (\w{4}) (\w{8})", line)
        if match and match[2] in ("0001", "0002", "0003"):
            value = int(match[4], 16)
            if value >= 1 << 31:
                value -= 1 << 32
            events.append((names.get(match[1], "?"), int(match[2], 16), int(match[3], 16), value))
    return events


class Listener:
    """One long-running getevent, so each action can be checked without restarting it."""

    def __enter__(self):
        self.lines = []
        # A terminal keeps getevent's output from sitting in a buffer.
        self.process = subprocess.Popen(
            ["adb", "shell", "-tt", "getevent -q"], stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True,
        )
        self.reader = threading.Thread(target=self._read, daemon=True)
        self.reader.start()
        time.sleep(1.5)
        self.names = device.input_nodes()
        return self

    def __exit__(self, *_):
        self.process.kill()

    def _read(self):
        for line in self.process.stdout:
            self.lines.append(line)

    def during(self, action, settle=0.5):
        start = len(self.lines)
        action()
        time.sleep(settle)
        events = []
        for line in self.lines[start:]:
            match = re.match(r"(/dev/input/event\d+): (\w{4}) (\w{4}) (\w{8})", line)
            if match and match[2] in ("0001", "0002", "0003"):
                value = int(match[4], 16)
                value -= (1 << 32) if value >= 1 << 31 else 0
                events.append((self.names.get(match[1], "?"), int(match[2], 16), int(match[3], 16), value))
        return events
