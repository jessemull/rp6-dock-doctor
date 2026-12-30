"""The D-pad reaches every control on every tab, and Left goes back to the tabs."""

import device
import state
import ui

ORDER = 91

# Tab name to the controls its D-pad walk has to land on, by their text.
TABS = {
    "Dock": ["Enable RP6 Dock Doctor", "Use Retroid's Controls When Docked", "Setup", "Add"],
    "Gestures": ["Home As Back", "Select + L1 Back", "Select + R1 Exit", "Virtual Mouse"],
    "Controllers": ["Bluetooth", "Open button mapping"],
    "Extras": ["Use Extras", "Lock to Landscape", "Turn Off Handheld Screen Sooner"],
    "Auto-Close": ["Add"],
    "Settings": ["Show Status Notification", "Wait After Connecting (ms)",
                 "Wait After Disconnecting (ms)", "Retroid Gamepad Takeover", "Share", "Save",
                 "Clear", "Reset", "Licenses"],
    "Help": ["What Is Dock Doctor?", "Dock", "Settings", "Common Tasks", "Support"],
}
# Text right of this is in the pane, not in the tab rail.
PANE = 300


def under_ring(box, found):
    left, top, right, bottom = box
    return {node.text for node in found if node.text
            and left - 4 <= node.centre[0] <= right + 4 and top - 4 <= node.centre[1] <= bottom + 4}


def step(name):
    ui.key(f"DPAD_{name}", wait=0.5)
    box = ui.ring()
    return box, (under_ring(box, ui.nodes()) if box else set())


def walk(report, tab, wanted):
    ui.tap(tab, wait=2, index=0)
    reached, unchanged, previous = set(), 0, None
    # The first press after a touch only shows the focus, still on the tab's name.
    for _ in range(3):
        box, words = step("RIGHT")
        if box and box[0] > PANE:
            break
    reached |= words
    # Right enters level with the tab's name, so go to the top before walking down.
    for _ in range(12):
        above, words = step("UP")
        reached |= words
        if above == box:
            break
        box = above
    for _ in range(30):
        # Rows with several controls are walked across before going down.
        for _ in range(3):
            across, words = step("RIGHT")
            reached |= words
            if across == box:
                break
            box = across
        box, words = step("DOWN")
        reached |= words
        here = (box, tuple(sorted(words)))
        unchanged = unchanged + 1 if here == previous else 0
        previous = here
        if unchanged >= 2:
            break
    missing = [name for name in wanted if not any(name in text for text in reached)]
    report.check(f"{tab}: the D-pad reaches every control", not missing,
                 f"never landed on {missing}; reached {sorted(reached)[:30]}")
    for _ in range(6):
        box, words = step("LEFT")
        if box and box[2] <= PANE:
            break
    report.check(f"{tab}: Left returns to the tabs", bool(box) and box[2] <= PANE, str(box))


def run(report):
    for tab, wanted in TABS.items():
        state.launch()
        walk(report, tab, wanted)
    device.sh("input keyevent HOME")
