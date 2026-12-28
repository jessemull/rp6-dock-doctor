"""Every status the Dock tab can show in normal use, and its two switches."""

import pads
import state
import tv
import ui

ORDER = 10

MASTER = "Enable RP6 Dock Doctor"
RETROID = "Use Retroid's Controls When Docked"


def shows(report, name, *expected):
    ui.wait_for(expected[0], 12)
    seen = ui.texts()
    missing = [text for text in expected if not any(text in line for line in seen)]
    report.check(name, not missing, f"missing {missing} in {seen[:22]}")


def flip(label):
    ui.tap(label, wait=3)


def run(report):
    one = pads.Pad("E2E Pad One")
    state.launch([one])
    shows(report, "undocked, controller off", "Waiting for Your Controller", "Undocked",
          "No TV connected", "Standby", "Starts when you dock", "None")
    one.on()
    shows(report, "undocked, ready", "Ready to Dock", "Connected", one.name)
    one.off()
    tv.dock()
    shows(report, "docked, no controller", "Waiting for Your Controller", "Docked", "TV connected",
          "Starts when your controller is ready", "None")
    one.on(12)
    shows(report, "docked, playing", "Playing With Your Controller", "On", "Your controller is in use",
          "Connected", one.name)
    flip(RETROID)
    shows(report, "Retroid's controls switch on", "Using Retroid's Controls", "Off",
          "Use Retroid's Controls When Docked is on")
    flip(RETROID)
    shows(report, "Retroid's controls switch off", "Playing With Your Controller")
    flip(MASTER)
    shows(report, "master switch off", "RP6 Dock Doctor Is Off", "Turn it on below")
    flip(MASTER)
    shows(report, "master switch on again", "Playing With Your Controller")
    one.off()
    shows(report, "controller turned off", "Waiting for Your Controller")
    tv.undock()

    two = pads.Pad("E2E Pad Two")
    state.launch([one, two])
    tv.dock()
    two.on(12)
    shows(report, "players 2-4 without Controller 1", "Players 2–4 Are Playing",
          "Turn on Controller 1 to join as Player 1.")
    two.off()
    tv.undock()

    state.launch([one], dock_controller="BuiltIn")
    shows(report, "undocked with Retroid's controls", "Ready to Dock",
          "You'll play with the Retroid's own controls.")
    tv.dock()
    shows(report, "docked with Retroid's controls", "Using Retroid's Controls", "Docked")
