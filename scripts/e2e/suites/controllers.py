"""Assigning, clearing and moving controllers across the four players, and all four playing."""

import time

import device
import pads
import state
import tv
import ui

ORDER = 70

EMPTY = ("Choose a controller…", "Connect a controller…")


def seats():
    found = (state.saved("controller_slot_ids") or "").split("\n")
    return (found + [""] * 4)[:4]


def expect(report, label, *wanted):
    """[wanted] are the pads expected for Player 1 to 4, None for an empty seat."""
    ids = [pad.id if pad else "" for pad in wanted]
    ids += [""] * (4 - len(ids))
    report.check(label, seats() == ids, f"saved {seats()}, wanted {ids}")


def card(player):
    """Scrolls to a player's card and returns the screen's elements."""
    title = f"Controller {player}"
    ui.scroll(down=False, times=3)
    for _ in range(5):
        found = ui.nodes()
        node = next((node for node in found if node.text == title), None)
        if node and node.bounds[3] - node.bounds[1] > 0 and node.centre[1] < 900:
            return found, node
        ui.scroll()
    raise RuntimeError(f"no {title} card: {ui.texts()}")


def on_card(player, labels):
    found, title = card(player)
    near = [node for node in found if node.text in labels
            and abs(node.centre[1] - title.centre[1]) < 90 and node.centre[0] > title.centre[0]]
    if not near:
        raise RuntimeError(f"no {labels} on Controller {player}: {ui.texts()}")
    return min(near, key=lambda node: abs(node.centre[1] - title.centre[1]))


def choose(player, pad, shown):
    """Opens a player's menu, whose button now reads [shown], and picks [pad] or None."""
    ui.tap_at(*on_card(player, shown).centre)
    ui.tap(pad.name if pad else "None", wait=2.5)


def move(player, direction):
    ui.tap_at(*on_card(player, (f"Move {direction}, Controller {player}",)).centre, wait=2.5)


def assign(report):
    everyone = [pads.Pad(f"E2E Seat {letter}") for letter in "ABCD"]
    a, b, c, d = everyone
    state.launch()
    for pad in everyone:
        pad.on(3)
    ui.tap("Controllers", wait=3, index=0)
    for player, pad in enumerate(everyone, 1):
        choose(player, pad, EMPTY)
    expect(report, "a controller assigned to each of the four players", a, b, c, d)

    move(1, "down")
    expect(report, "Move down swaps Players 1 and 2", b, a, c, d)
    move(4, "up")
    expect(report, "Move up swaps Players 4 and 3", b, a, d, c)

    choose(3, None, (d.name,))
    expect(report, "None clears a player", b, a, None, c)
    ui.tap_at(*on_card(3, EMPTY).centre)
    open_menu = ui.texts()[-6:]
    report.check("a seated controller is not offered again", "None" in open_menu and d.name in open_menu
                 and a.name not in open_menu and b.name not in open_menu, str(open_menu))
    ui.tap(d.name, wait=2.5)
    expect(report, "the freed controller can be seated again", b, a, d, c)

    a.off(6)
    on_card(2, (a.name,))
    report.check("an assigned controller that is off is still shown", True)
    ui.tap_at(*on_card(2, (a.name,)).centre)
    report.check("its menu keeps it, marked as not connected",
                 a.name in ui.texts() and "Not connected" in ui.texts(), str(ui.texts()))
    ui.tap("None", wait=2.5)
    expect(report, "a controller that is off can be cleared", b, None, d, c)
    for pad in (b, c, d):
        pad.off(1)


def four_players(report):
    first = pads.Pad("E2E First")
    everyone = [pads.Pad(f"E2E Seat {letter}") for letter in "ABCD"]
    state.launch(everyone, home_as_back=False, combo_hold_kill_app=False)
    tv.dock()
    first.on()
    for pad in everyone:
        pad.on(6)
    report.check("four players: forwarding", device.wait_for_decision("Running", 30), device.decision())
    time.sleep(8)
    outputs = [device.BUILT_IN, "Dock Pad 2", "Dock Pad 3", "Dock Pad 4"]
    with pads.Listener() as listener:
        for player, (pad, output) in enumerate(zip(everyone, outputs), 1):
            events = listener.during(lambda: pad.press("south"), 1)
            reached = {name for name, kind, code, value in events
                       if kind == 1 and value == 1 and name != pad.name}
            # The firmware may add its own copy of a press; no other player may move.
            others = reached & set(outputs) - {output}
            report.check(f"four players: Player {player} plays as {output}",
                         output in reached and not others, str(sorted(reached)))
    for pad in everyone + [first]:
        pad.off(1)
    tv.undock()


def run(report):
    assign(report)
    four_players(report)
