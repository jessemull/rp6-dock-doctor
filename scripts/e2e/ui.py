"""Reading and tapping the screen. Text comes from the accessibility tree, never from pixels.

Controls are found by the fixed IDs in ids.py. Look one up by its words only when the wording is
what is being tested, or the control is Android's own.
"""

import re
import struct
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass

import device
import ids

# The focus highlight's outline colour, RGBA.
RING = b"\x6f\x81\x9a\xff"


@dataclass
class Node:
    text: str
    bounds: tuple
    enabled: bool
    checked: bool
    focused: bool
    id: str
    # The words of this element and of everything inside it.
    words: list

    @property
    def centre(self):
        left, top, right, bottom = self.bounds
        return (left + right) // 2, (top + bottom) // 2


# Where a page ends on the RP6, below the status bar and above the navigation bar.
PAGE_TOP, PAGE_BOTTOM = 80, 1020


def label(element):
    return element.get("text") or element.get("content-desc") or ""


def nodes():
    # The plain dump returns "null root node" for this app on the RP6; the all-windows one does not.
    # With auto-rotate off, a dump saves the screen's current rotation over the user's; put it back.
    device.sh("auto=$(settings get system accelerometer_rotation); "
              "rotation=$(settings get system user_rotation); "
              "rm -f /sdcard/e2e.xml; uiautomator dump --windows /sdcard/e2e.xml >/dev/null 2>&1; "
              'if [ "$auto" = 0 ]; then settings put system user_rotation "$rotation"; fi')
    xml = device.sh("cat /sdcard/e2e.xml 2>/dev/null")
    if not xml.startswith("<?xml"):
        return []
    found = []
    # Display 0 only: a simulated TV is a display of its own.
    screen = ET.fromstring(xml).find("display[@id='0']")
    for element in (screen.iter("node") if screen is not None else ()):
        box = tuple(int(n) for n in re.findall(r"\d+", element.get("bounds", "")))
        found.append(Node(
            label(element), box,
            element.get("enabled") == "true", element.get("checked") == "true",
            element.get("focused") == "true", element.get("resource-id", ""),
            [label(inside) for inside in element.iter("node") if label(inside)],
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


def find(id):
    """The control with this ID, or None while it is not showing."""
    matches = [node for node in nodes() if node.id == id and node.bounds[3] > node.bounds[1]]
    return matches[-1] if matches else None


def has_id(id):
    return find(id) is not None


def wait_for_id(id, seconds=10):
    end = time.time() + seconds
    while True:
        if has_id(id):
            return True
        if time.time() > end:
            return False
        time.sleep(0.5)


def words(id):
    """The text shown inside the control with this ID."""
    node = find(id)
    return node.words if node else []


def state(prefix):
    """What follows [prefix] in the ID that starts with it, such as the Dock headline's string name."""
    start = prefix + ":"
    return next((node.id[len(start):] for node in nodes() if node.id.startswith(start)), None)


def ids_shown():
    return [node.id for node in nodes() if node.id]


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


def tap_id(id, wait=1.5, packages=(device.PKG,)):
    node = find(id)
    if not node:
        raise RuntimeError(f"no {id} on screen: {ids_shown()[:14]} {texts()[:14]}")
    tap_at(*node.centre, wait=wait, packages=packages)


def reveal(id, x=1100):
    """Scrolls down, then back up, until the control with this ID shows and can be tapped."""
    for down in (True, False):
        for _ in range(5):
            node = find(id)
            # A row cut off by either end of the page has its centre past it, where a tap does nothing.
            if node and PAGE_TOP < node.centre[1] < PAGE_BOTTOM:
                return True
            scroll(down, x=x)
    return has_id(id)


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


def type_name(text):
    """Types [text] over the name in the rename box and saves it."""
    button = find(ids.DIALOG_CANCEL)
    if not button:
        raise RuntimeError(f"no rename box: {texts()[:14]}")
    # The name field is missing from the accessibility tree: it is 36 dp high, 18 dp above the buttons.
    density = int(re.findall(r"\d+", device.sh("wm density"))[-1]) / 160
    tap_at(find(ids.DIALOG_RENAME).centre[0], int(button.bounds[1] - 36 * density), wait=2)
    device.sh("input keyevent 123; input keyevent " + "67 " * 30)
    device.sh(f"input text {device.quote(text.replace(' ', '%s'))}")
    time.sleep(1)
    tap_id(ids.DIALOG_CONFIRM, wait=2.5)


def keyboard_shown():
    return "mInputShown=true" in device.sh("dumpsys input_method")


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
