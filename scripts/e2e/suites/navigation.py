"""The D-pad reaches every control on every tab, and Left goes back to the tabs."""

import device
import ids
import pads
import state
import ui

ORDER = 91

# Tab to the controls its D-pad walk has to land on, by their IDs.
TABS = {
    "Dock": [ids.MASTER, ids.RETROID_CONTROLS, ids.OPEN_SETUP, ids.ADD_TILE],
    "Gestures": [ids.GESTURE_HOME_AS_BACK, ids.GESTURE_SELECT_L1, ids.GESTURE_SELECT_R1,
                 ids.GESTURE_VIRTUAL_MOUSE],
    "Controllers": [ids.BLUETOOTH, ids.MAP_BUTTONS, ids.slot(1, "rename"), ids.slot(1, "map")],
    "Extras": [ids.USE_EXTRAS, ids.part(ids.extra_number("fan"), "raise"),
               *(ids.extra(extra) for extra in ("tv_landscape", "performance", "fan", "refresh_rate", "charge_separation",
                                                "stick_lights", "vibration", "do_not_disturb"))],
    "Emulators": [ids.AUTO_CLOSE_ADD],
    "Settings": [ids.NOTIFICATIONS, ids.BLUETOOTH_RECONNECT, ids.extra("gamepad_takeover"),
                 # Down goes from plus to plus, so only the first number is walked across.
                 ids.part(ids.CONNECT_DELAY, "field"), ids.part(ids.CONNECT_DELAY, "raise"),
                 ids.part(ids.DISCONNECT_DELAY, "raise"),
                 ids.SAVE_BACKUP, ids.RESTORE_BACKUP, ids.SHARE_REPORT, ids.SAVE_REPORT, ids.CLEAR_LOGS,
                 ids.RESET_APP, ids.CHECK_UPDATES, ids.LICENSES],
    "Help": [ids.help_topic(topic) for topic in ("about-app", "dock", "settings", "tasks", "support")],
}
# Text right of this is in the pane, not in the tab rail.
PANE = 300


def under_ring(box, found):
    left, top, right, bottom = box
    # A controller's card shows the same ring around all of it while one of its buttons has the focus, so
    # there the button has to say so itself.
    return {node.id for node in found if node.id
            and (node.focused or not node.id.startswith("controllers:slot:"))
            and left - 4 <= node.centre[0] <= right + 4 and top - 4 <= node.centre[1] <= bottom + 4}


def step(name):
    ui.key(f"DPAD_{name}", wait=0.5)
    box = ui.ring()
    return box, (under_ring(box, ui.nodes()) if box else set())


def enter_pane():
    """From a tab's name to the top of its pane: where the ring is, and the IDs passed on the way."""
    reached = set()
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
    return box, reached


def walk(report, tab, wanted):
    ui.tap_id(ids.rail(tab), wait=2)
    box, reached = enter_pane()
    unchanged, previous = 0, None
    for _ in range(30):
        # Rows with several controls are walked across before going down.
        for _ in range(3):
            across, words = step("RIGHT")
            reached |= words
            if across == box:
                break
            box = across
        # Down keeps to the right end of a player's card, so its other buttons are to the left.
        on_card = next((id.rsplit(":", 1)[0] + ":" for id in words if id.startswith("controllers:slot:")), None)
        for _ in range(4):
            if not on_card or not any(id.startswith(on_card) for id in set(wanted) - reached):
                break
            box, words = step("LEFT")
            reached |= words
        box, words = step("DOWN")
        reached |= words
        here = (box, tuple(sorted(words)))
        unchanged = unchanged + 1 if here == previous else 0
        previous = here
        if unchanged >= 2:
            break
    missing = [id for id in wanted if id not in reached]
    report.check(f"{tab}: the D-pad reaches every control", not missing,
                 f"never landed on {missing}; reached {sorted(reached)[:30]}")
    for _ in range(6):
        box, words = step("LEFT")
        if box and box[2] <= PANE:
            break
    report.check(f"{tab}: Left returns to the tabs", bool(box) and box[2] <= PANE, str(box))


def run(report):
    # A player's own buttons are off without a controller.
    pad = pads.Pad("E2E Seat A").on()
    for tab, wanted in TABS.items():
        # Customize, so that the fan speed shows.
        state.launch([pad], system_extra_choices=["fan=customize"])
        walk(report, tab, wanted)
    pad.off(1)
    device.sh("input keyevent HOME")
