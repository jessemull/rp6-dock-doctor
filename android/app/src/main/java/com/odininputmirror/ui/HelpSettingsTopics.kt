package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun DockSettingsTopic() {
    HelpBody("These live on the Dock tab.")
    HelpSetting(
        "RP6 Dock Doctor Setup",
        "Opens the guided setup. Use it to allow the notification, choose Automatic Forwarding, and assign pads.",
    )
    HelpSetting(
        "Dock Status",
        "Display shows Docked or Undocked. Forwarding shows On, Off, Starting, Scanning, or Standby. " +
            "Controllers shows Ready, Need Built-In, or Need External. The line under the heading names the next " +
            "thing to fix.",
    )
    HelpSetting(
        "Enable RP6 Dock Doctor",
        "Turns the whole app on or off. Default is on. Off stops forwarding, extras, and emulator restarts.",
    )
    HelpSetting(
        "Automatic Forwarding",
        "When this is on, docking starts forwarding as soon as an assigned pad is present. Default is on. " +
            "Turn it off if you want to dock and keep the handheld in charge until you start forwarding yourself.",
    )
    HelpSetting(
        "TV Controller Mode",
        "On uses the external pad while docked. Off keeps the handheld buttons while the picture is on the TV. " +
            "The choice stays set after you undock, so you can pick it before the next dock.",
    )
}

@Composable
internal fun ControllersTopic() {
    HelpBody("These live on the Controllers tab.")
    HelpSetting(
        "Connect Controllers",
        "Opens system Bluetooth settings. Pair or power on the pad there. The pad then appears in the slot menus.",
    )
    HelpSetting(
        "Controller 1",
        "This pad becomes Player 1. The app forwards it onto the built-in controller. " +
            "If Controller 1 is empty and another slot is filled, the app uses the first connected pad that those " +
            "other slots do not reserve. " +
            "If Controller 1 is assigned, Player 1 waits until that pad is present.",
    )
    HelpSetting(
        "Controllers 2, 3, and 4",
        "Each filled slot becomes a Dock Pad while that pad is connected. Only assigned pads fill these slots. " +
            "Move a pad to another slot to change its player number.",
    )
    HelpSetting(
        "Empty Slots",
        "Clearing every slot returns the app to using any connected pad. Assign slots again when you want a fixed " +
            "player order.",
    )
}

@Composable
internal fun GesturesTopic() {
    HelpBody("These shortcuts work on the forwarded pad while forwarding is running. All three start off.")
    HelpSetting(
        "Home As Back",
        "A short Home press on the external pad sends Back. A press shorter than 700 milliseconds counts. " +
            "A longer hold sends nothing. Many pads use a long Home hold to power off. " +
            "Some emulators read the pad directly and ignore this Back key.",
    )
    HelpSetting(
        "Select + Start Exit",
        "Hold Select and Start for 3 seconds to close the app in front. " +
            "The combo reads the physical buttons, so a remap of A or B leaves this shortcut in place.",
    )
    HelpSetting(
        "Virtual Mouse",
        "Select + R3 turns cursor mode on or off. The stick moves the pointer. A left-clicks. B right-clicks. " +
            "R1 opens or closes the notification shade. These mouse buttons also read the physical pad.",
    )
}

@Composable
internal fun ExtrasTopic() {
    HelpBody(
        "These live on the Extras tab. Each extra applies while docked and restores the previous value when you undock.",
    )
    HelpSetting(
        "Enable Extras",
        "Turns the extras below on or off as a group. Default is off. You can still choose which extras you want " +
            "while this switch is off. " +
            "The choices take effect after you turn the group on and dock.",
    )
    HelpSetting(
        "Gamepad Takeover",
        "Lets the docked TV path own the built-in gamepad through a Retroid system setting.",
    )
    HelpSetting(
        "Landscape Mode",
        "Locks the display to landscape while docked. Undock restores the previous rotation setting.",
    )
    HelpSetting(
        "Dim Screen",
        "Shortens the pocket screen timeout to 15 seconds while docked, so the handheld panel sleeps sooner. " +
            "Undock restores the previous timeout.",
    )
    HelpSetting(
        "Performance Fan Mode",
        "Raises the fan profile while docked. Some firmware builds ignore this setting.",
    )
}

@Composable
internal fun EmulatorsTopic() {
    HelpBody("These live on the Emulators tab.")
    HelpBody(
        "Turn on an emulator if you want RP6 Dock Doctor to restart it when you dock or undock. " +
            "A restart lets that emulator pick up the new controller layout. The restart force-stops the app. " +
            "Leave the switch off if you want the emulator to stay open.",
    )
    HelpSetting(
        "On Connect",
        "Milliseconds to wait after the display connects before restarting the chosen emulators. Default is 300.",
    )
    HelpSetting(
        "On Disconnect",
        "Milliseconds to wait after the display disconnects before restarting the chosen emulators. Default is 750.",
    )
}

@Composable
internal fun SettingsTopic() {
    HelpBody("These live on the Settings tab.")
    HelpSetting(
        "Map Controls",
        "Opens mapping for the assigned controller. Assign a pad on the Controllers tab first. " +
            "Use this when a button, stick, or trigger lands on the wrong control.",
    )
    HelpSetting(
        "Built-In Controller",
        "Chooses which controller is the handheld pad if detection picked the wrong one. " +
            "Turn off Automatic Forwarding on the Dock tab before you change this.",
    )
    HelpSetting(
        "Forward Rumble",
        "Default is on. The RP6 built-in pad has no force feedback channel, so game rumble still reaches the " +
            "handheld motor. " +
            "The daemon rumble command is a stub today. This switch records the choice and arms Test Rumble.",
    )
    HelpSetting(
        "Strength (%)",
        "Sets how hard a test pulse is, from 0 to 100. Default is 100. The value is saved while RP6 Dock Doctor is on.",
    )
    HelpSetting(
        "Test Rumble",
        "Sends a short rumble command while forwarding is running. The command proves the control path. " +
            "It does not yet prove that the external pad vibrates.",
    )
    HelpSetting(
        "Status Notification",
        "Allows the status notification. The notification reports when forwarding is waiting, active, or failed. " +
            "You can also change this in the system notification settings.",
    )
    HelpSetting(
        "Share Diagnostics",
        "Packages a report you can attach when you ask for help.",
    )
    HelpSetting(
        "Save Diagnostics",
        "Saves that same report under Downloads.",
    )
    HelpSetting(
        "Clear Logs",
        "Empties the log. Clear it before you reproduce a bug, then save or share a fresh report.",
    )
    HelpSetting(
        "Restore Stock",
        "Turns RP6 Dock Doctor off and undoes every system change: stops forwarding, brings back hidden controllers, " +
            "writes back dock extras, and turns Bluetooth back on after an interrupted bounce. Your settings stay. " +
            "A report lists each step.",
    )
    HelpSetting(
        "Reset RP6 Dock Doctor",
        "Runs Restore Stock, then returns settings, controller slots, mappings, and the Bluetooth pad list to " +
            "first-run defaults. " +
            "If Restore Stock cannot undo something, nothing is cleared. " +
            "Forwarding stays off afterwards, even while docked, until you turn on Enable RP6 Dock Doctor in Dock. " +
            "Confirm in the dialog. You stay on Settings. Open Setup from Dock when you want the wizard again.",
    )
}
