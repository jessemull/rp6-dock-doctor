"""Every status the Dock tab can show in normal use, and its two switches."""

import ids
import pads
import state
import tv
import ui

ORDER = 10



def on_screen(wanted):
    """[wanted] is an ID, or an ID and text expected inside it."""
    if isinstance(wanted, str):
        return ui.has_id(wanted)
    id, text = wanted
    return any(text in word for word in ui.words(id))


def shows(report, name, *expected):
    first = expected[0]
    ui.wait_for_id(first if isinstance(first, str) else first[0], 12)
    missing = [wanted for wanted in expected if not on_screen(wanted)]
    report.check(name, not missing, f"missing {missing} in {ui.ids_shown()} {ui.texts()[:22]}")


def flip(id):
    ui.tap_id(id, wait=3)


def run(report):
    one = pads.Pad("E2E Pad One")
    state.launch([one])
    shows(report, "undocked, controller off", ids.headline("dock_overall_no_controller"),
          ids.value("display", "dock_undocked"), ids.detail("display", "dock_detail_no_tv"),
          ids.value("forwarding", "dock_standby"), ids.detail("forwarding", "dock_detail_starts_when_docked"),
          ids.value("controller", "dock_no_external_controller_detected"))
    one.on()
    shows(report, "undocked, ready", ids.headline("dock_overall_ready"),
          ids.value("controller", "dock_controller_connected"),
          (ids.detail("controller", "dock_detail_your_controller"), one.name))
    one.off()
    tv.dock()
    shows(report, "docked, no controller", ids.headline("dock_overall_no_controller"),
          ids.value("display", "dock_docked"), ids.detail("display", "dock_detail_tv_connected"),
          ids.detail("forwarding", "dock_detail_starts_when_ready"),
          ids.value("controller", "dock_no_external_controller_detected"))
    one.on(12)
    shows(report, "docked, playing", ids.headline("dock_overall_playing"), ids.value("forwarding", "dock_on"),
          ids.detail("forwarding", "dock_detail_in_use"), ids.value("controller", "dock_controller_connected"),
          (ids.detail("controller", "dock_detail_your_controller"), one.name))
    flip(ids.RETROID_CONTROLS)
    shows(report, "Retroid's controls switch on", ids.headline("dock_overall_retroid_controls"),
          ids.value("forwarding", "dock_off"), ids.summary("dock_summary_retroid_controls"))
    flip(ids.RETROID_CONTROLS)
    shows(report, "Retroid's controls switch off", ids.headline("dock_overall_playing"))
    flip(ids.MASTER)
    shows(report, "master switch off", ids.headline("dock_overall_off"), ids.summary("dock_summary_off"))
    flip(ids.MASTER)
    shows(report, "master switch on again", ids.headline("dock_overall_playing"))
    one.off()
    shows(report, "controller turned off", ids.headline("dock_overall_no_controller"))
    tv.undock()

    two = pads.Pad("E2E Pad Two")
    state.launch([one, two])
    tv.dock()
    two.on(12)
    shows(report, "players 2-4 without Controller 1", ids.headline("dock_overall_players_two_to_four"),
          ids.summary("dock_summary_players_two_to_four"))
    two.off()
    tv.undock()

    state.launch([one], dock_controller="BuiltIn")
    shows(report, "undocked with Retroid's controls", ids.headline("dock_overall_ready"),
          ids.summary("dock_summary_ready_retroid"))
    tv.dock()
    shows(report, "docked with Retroid's controls", ids.headline("dock_overall_retroid_controls"),
          ids.value("display", "dock_docked"))
