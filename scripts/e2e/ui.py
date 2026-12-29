"""Reading and tapping the screen. Text comes from the accessibility tree, never from pixels."""

import re
import struct
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass

import device

# The focus highlight's outline colour, RGBA.
RING = b"\x6f\x81\x9a\xff"


@dataclass
class Node:
    text: str
    bounds: tuple
    enabled: bool
    checked: bool
    focused: bool

    @property
    def centre(self):
        left, top, right, bottom = self.bounds
        return (left + right) // 2, (top + bottom) // 2


def nodes():
    # The plain dump returns "null root node" for this app on the RP6; the all-windows one does not.
    device.sh("rm -f /sdcard/e2e.xml; uiautomator dump --windows /sdcard/e2e.xml >/dev/null 2>&1")
    xml = device.sh("cat /sdcard/e2e.xml 2>/dev/null")
    if not xml.startswith("<?xml"):
        return []
    found = []
    # Display 0 only: a simulated TV is a display of its own.
    screen = ET.fromstring(xml).find("display[@id='0']")
    for element in (screen.iter("node") if screen is not None else ()):
        box = tuple(int(n) for n in re.findall(r"\d+", element.get("bounds", "")))
        found.append(Node(
            element.get("text") or element.get("content-desc") or "", box,
            element.get("enabled") == "true", element.get("checked") == "true",
            element.get("focused") == "true",
        ))
    return found


def texts():
    return [node.text for node in nodes() if node.text]


def has(part):
    return any(part in text for text in texts())


def wait_for(part, seconds=10):
    end = time.time() + seconds
    while True:
        if has(part):
            return True
        if time.time() > end:
            return False
        time.sleep(0.5)


def require_front(packages=(device.PKG,)):
    current = device.front()
    if current not in packages:
        raise RuntimeError(f"refusing to tap: {current or 'nothing'} is in front")


def tap_at(x, y, wait=1.5, packages=(device.PKG,)):
    require_front(packages)
    device.sh(f"input tap {x} {y}")
    time.sleep(wait)


def tap(label, wait=1.5, index=-1, packages=(device.PKG,)):
    """Taps the element whose text is exactly [label]; the last one when there are several."""
    matches = [node for node in nodes() if node.text == label]
    if not matches:
        raise RuntimeError(f"no {label!r} on screen: {texts()[:14]}")
    tap_at(*matches[index].centre, wait=wait, packages=packages)


def scroll(down=True, times=1, x=1100):
    require_front()
    start, end = (900, 250) if down else (250, 900)
    for _ in range(times):
        device.sh(f"input swipe {x} {start} {x} {end} 250")
        time.sleep(0.6)
    time.sleep(0.8)


def key(name, wait=0.6):
    require_front()
    device.sh(f"input keyevent {name}")
    time.sleep(wait)


def screenshot(path):
    with open(path, "wb") as file:
        file.write(device.adb("exec-out", "screencap", "-p", binary=True))


def ring():
    """The box around the focus highlight, or None when nothing shows one."""
    raw = device.adb("exec-out", "screencap", binary=True)
    width, height = struct.unpack("<II", raw[:8])
    pixels = raw[len(raw) - width * height * 4:]
    xs, ys = [], []
    at = pixels.find(RING)
    while at != -1:
        if at % 4 == 0:
            ys.append(at // 4 // width)
            xs.append(at // 4 % width)
        at = pixels.find(RING, at + 1)
    return (min(xs), min(ys), max(xs), max(ys)) if xs else None
