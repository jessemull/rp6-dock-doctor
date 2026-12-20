package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.odininputmirror.BuildConfig

@Composable
internal fun RecoveryTopic() {
    HelpSetting(
        "Before You Uninstall",
        "Run Restore Stock in Settings first. Uninstalling deletes the record of what dock extras replaced, " +
            "so an extra applied at that moment would stay applied.",
    )
    HelpSetting(
        "Force Stop",
        "Force stop closes the app but not forwarding, which keeps running with the pad hidden from other apps. " +
            "Open the app again, or run Restore Stock to stop it.",
    )
    HelpSetting(
        "Go Back to an Older Version",
        "Android will not install an older version over a newer one. Run Restore Stock, uninstall, then install the " +
            "older version.",
    )
    HelpSetting(
        "If the App Will Not Open",
        "Reboot. That stops forwarding and brings back hidden controllers. Rotation and screen timeout can be " +
            "changed in Display settings. " +
            "Performance Fan Mode and Gamepad Takeover need the app: open it and run Restore Stock.",
    )
}

@Composable
internal fun TasksTopic() {
    HelpSetting(
        "Play Docked with One Pad",
        "Assign Controller 1. Turn on Enable RP6 Dock Doctor and Automatic Forwarding. Dock the handheld. Turn the " +
            "pad on.",
    )
    HelpSetting(
        "Set Up Local Multiplayer",
        "Assign Controllers 2, 3, and 4. Dock, then map Dock Pad 2, Dock Pad 3, and Dock Pad 4 in the emulator.",
    )
    HelpSetting(
        "Leave a Game",
        "Turn on Select + Start Exit in Gestures. Hold Select and Start for 3 seconds.",
    )
    HelpSetting(
        "Use the Handheld Buttons on the TV",
        "Turn off TV Controller Mode on Dock, on the notification, or on the Quick Settings tile.",
    )
    HelpSetting(
        "Fix a Pad Whose Buttons Are Wrong",
        "Assign the pad. Open Settings, choose Map Controls, and map the controls that land wrong.",
    )
    HelpSetting(
        "Reopen Setup",
        "Open Dock and choose Setup.",
    )
    HelpSetting(
        "Collect a Report",
        "Reproduce the problem. Open Settings. Save Diagnostics or Share Diagnostics.",
    )
}

@Composable
internal fun ProblemsTopic() {
    HelpBody("Start from what you see.")
    HelpSetting(
        "The TV Stays Black",
        "Check the dock cable and the TV input. If HDMI stays dead after you undock, reboot with the dock attached.",
    )
    HelpSetting(
        "Forwarding Stays on Standby",
        "Read the Dock Status line. Dock the handheld, turn on Automatic Forwarding, and wake the assigned pad. " +
            "Confirm that Enable RP6 Dock Doctor is on.",
    )
    HelpSetting(
        "The Pad Does Nothing in the Game",
        "Confirm Forwarding is On and Controllers is Ready. Map the emulator to Retroid Pocket Controller. " +
            "For players 2 through 4, map the matching Dock Pad.",
    )
    HelpSetting(
        "Both Players Move as Player 1",
        "Assign each pad to its own slot. Map the second emulator seat to Dock Pad 2.",
    )
    HelpSetting(
        "Two Controllers Have the Same Name",
        "Each gets a short tag, such as the end of its Bluetooth address. Open Controllers and press a button on a " +
            "pad: its controller lights up.",
    )
    HelpSetting(
        "The Emulator Still Sees the Bluetooth Pad",
        "Forwarding hides that pad from other apps while it runs. Confirm Forwarding is On, then restart the emulator.",
    )
    HelpSetting(
        "Rumble Stays on the Handheld",
        "That is the current RP6 path. Game rumble uses the handheld motor. Test Rumble only checks the command path.",
    )
    HelpSetting(
        "Select + Start Does Nothing",
        "Turn on Select + Start Exit in Gestures. Hold both buttons for a full 3 seconds while forwarding is running.",
    )
    HelpSetting(
        "Reset Left the Wizard Closed",
        "That is expected. Reset stays on Settings. Open Dock and choose Setup when you want the wizard.",
    )
}

@Composable
internal fun SupportTopic() {
    HelpBody("Version ${BuildConfig.VERSION_NAME}.")
    HelpBody(
        "RP6 Dock Doctor is free software under the GNU General Public License v2.0. " +
            "It is a fork of Docking Enhancer by Ezequiel-CE.",
    )
    HelpBody(
        "If something breaks, clear the logs, reproduce the problem, then save or share diagnostics from Settings.",
    )
}
