"""Assigning, clearing and moving controllers across the four players, and all four playing."""

import time

import device
import ids
import pads
import state
import tv
import ui

ORDER = 70



def seats():
    found = (state.saved("controller_slot_ids") or "").split("\n")
    return (found + [""] * 4)[:4]


def expect(report, label, *wanted):
    """[wanted] are the pads expected for Player 1 to 4, None for an empty seat."""
    ids_wanted = [pad.id if pad else "" for pad in wanted]
    ids_wanted += [""] * (4 - len(ids_wanted))
    report.check(label, seats() == ids_wanted, f"saved {seats()}, wanted {ids_wanted}")


def card(player, part="select"):
    """Scrolls to a part of a player's card and returns the part's ID."""
    wanted = ids.slot(player, part)
    ui.scroll(down=False, times=3)
    for _ in range(5):
        node = ui.find(wanted)
        # The last card's button sits just below 900 with the list scrolled to its end.
        if node and node.centre[1] < 1000:
            return wanted
        ui.scroll()
    raise RuntimeError(f"no {wanted}: {ui.ids_shown()}")


def choose(player, pad):
    """Opens a player's menu and picks [pad], or None."""
    ui.tap_id(card(player))
    if pad:
        ui.tap(pad.name, wait=2.5)
    else:
        ui.tap_id(ids.MENU_NONE, wait=2.5)


def move(player, direction):
    ui.tap_id(card(player, direction), wait=2.5)


def assign(report):
    everyone = [pads.Pad(f"E2E Seat {letter}") for letter in "ABCD"]
    a, b, c, d = everyone
    state.launch()
    for pad in everyone:
        pad.on(3)
    ui.tap_id(ids.rail("Controllers"), wait=3)
    for player, pad in enumerate(everyone, 1):
        choose(player, pad)
    expect(report, "a controller assigned to each of the four players", a, b, c, d)

    move(1, "down")
    expect(report, "Move down swaps Players 1 and 2", b, a, c, d)
    move(4, "up")
    expect(report, "Move up swaps Players 4 and 3", b, a, d, c)

    choose(3, None)
    expect(report, "None clears a player", b, a, None, c)
    ui.tap_id(card(3))
    offered = ui.words(ids.MENU)
    report.check("a seated controller is not offered again", ui.has_id(ids.MENU_NONE) and d.name in offered
                 and a.name not in offered and b.name not in offered, str(offered))
    ui.tap(d.name, wait=2.5)
    expect(report, "the freed controller can be seated again", b, a, d, c)

    a.off(6)
    report.check("an assigned controller that is off is still shown", a.name in ui.words(card(2)),
                 str(ui.words(ids.slot(2, "select"))))
    ui.tap_id(card(2))
    report.check("its menu keeps it, marked as not connected",
                 a.name in ui.words(ids.MENU_AWAY) and "Not connected" in ui.words(ids.MENU_AWAY),
                 str(ui.words(ids.MENU)))
    ui.tap_id(ids.MENU_NONE, wait=2.5)
    expect(report, "a controller that is off can be cleared", b, None, d, c)
    for pad in (b, c, d):
        pad.off(1)


def rename(report):
    """A name of the user's own, given on the card, with the controller on and then off."""
    pad = pads.Pad("E2E Seat A")
    state.launch([pad])
    pad.on(3)
    ui.tap_id(ids.rail("Controllers"), wait=3)

    def called(label, name):
        kept = state.saved(pad.id, "pad_names")
        report.check(f"{label}: saved", kept == name, repr(kept))
        words = ui.words(card(1))
        report.check(f"{label}: shown on the card", (name or pad.name) in words, str(words))

    ui.tap_id(card(1, "rename"))
    report.check("the pencil opens the rename box", ui.has_id(ids.DIALOG_RENAME), str(ui.texts()[-6:]))
    ui.type_name("Couch Pad")
    called("a new name", "Couch Pad")
    report.check("the assignment keeps the controller's own name",
                 (state.saved("controller_slot_names") or "").split("\n")[0] == pad.name,
                 state.saved("controller_slot_names"))
    pad.off(6)
    ui.tap_id(card(1, "rename"))
    ui.type_name("Spare Pad")
    called("a new name with the controller off", "Spare Pad")
    ui.tap_id(card(1, "rename"))
    ui.tap_id(ids.DIALOG_ORIGINAL_NAME, wait=2.5)
    called("Use Original Name", None)


def four_players(report):
    first = pads.Pad("E2E First")
    everyone = [pads.Pad(f"E2E Seat {letter}") for letter in "ABCD"]
    state.launch(everyone, home_as_back=False, select_r1_home=False)
    tv.dock()
    first.on()
    for pad in everyone:
        pad.on(6)
    report.check("four players: forwarding", device.wait_for_decision("Running", 30), device.decision())
    time.sleep(8)
    plays_as(report, "four players", everyone)
    without_a_drop(report, everyone)
    for pad in everyone + [first]:
        pad.off(1)
    tv.undock()


def plays_as(report, label, players):
    """Each of [players], in order, moves its own player's output and no other. None is not pressed."""
    outputs = [device.BUILT_IN, "Dock Pad 2", "Dock Pad 3", "Dock Pad 4"]
    with pads.Listener() as listener:
        for player, (pad, output) in enumerate(zip(players, outputs), 1):
            if pad is None:
                continue
            events = listener.during(lambda: pad.press("south"), 1)
            reached = {name for name, kind, code, value in events
                       if kind == 1 and value == 1 and name != pad.name}
            # The firmware may add its own copy of a press; no other player may move.
            others = reached & set(outputs) - {output}
            report.check(f"{label}: Player {player} plays as {output}",
                         output in reached and not others, str(sorted(reached)))


def dock_pads():
    """{name: event node} for the Dock Pads."""
    return {name: path for path, name in device.input_nodes().items() if name.startswith("Dock Pad")}


def without_a_drop(report, everyone):
    """A new order, and the Retroid's controls and back, leave the daemon and its Dock Pads alone."""
    a, b, c, d = everyone
    daemon, before = device.daemons(), dock_pads()

    def same(label, players):
        time.sleep(8)
        report.check(f"{label} keeps the daemon", device.daemons() == daemon, f"{daemon} {device.daemons()}")
        report.check(f"{label} keeps every Dock Pad", len(before) == 3 and dock_pads() == before,
                     f"{before} {dock_pads()}")
        plays_as(report, f"after {label}", players)

    ui.tap_id(ids.rail("Controllers"), wait=3)
    order = seats()
    move(2, "down")
    report.check("Players 2 and 3 swapped", seats() == [order[0], order[2], order[1], order[3]], str(seats()))
    same("swapping Players 2 and 3", [a, c, b, d])
    move(1, "down")
    report.check("Players 1 and 2 swapped", seats() == [order[2], order[0], order[1], order[3]], str(seats()))
    same("swapping Players 1 and 2", [c, a, b, d])
    ui.tap_id(ids.rail("Dock"), wait=3)
    ui.tap_id(ids.RETROID_CONTROLS, wait=3)
    # Controller 1 waits, and Android sees it as itself again.
    same("the Retroid's controls on", [None, a, b, d])
    ui.tap_id(ids.RETROID_CONTROLS, wait=3)
    same("the Retroid's controls off", [c, a, b, d])


def run(report):
    assign(report)
    rename(report)
    four_players(report)
