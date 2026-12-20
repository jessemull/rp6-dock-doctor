package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun AboutAppTopic() {
    HelpBody(
        "RP6 Dock Doctor lets a Retroid Pocket 6 play like a console. Dock the handheld, " +
            "turn on a controller, and play. Player 1 is forwarded onto the built-in pad, so " +
            "games and emulators see the Retroid controller. Controllers 2, 3, and 4 become " +
            "Dock Pads for local multiplayer.",
    )
    HelpBody(
        "The app exists because a docked RP6 does not hand an external pad to every game " +
            "the way a console does. Many games and emulators keep listening to the built-in " +
            "controls. This app takes the assigned pad and replays it where those games already look.",
    )
    HelpBody(
        "RP6 Dock Doctor is a GPL-2.0 fork of Docking Enhancer by Ezequiel-CE, " +
            "extended for the Retroid Pocket 6. It runs on the stock firmware.",
    )
    HelpBody(
        "If the TV stays black after you undock, reboot with the dock attached. " +
            "That HDMI failure is a firmware bug.",
    )
}

@Composable
internal fun FirstSessionTopic() {
    HelpBody("Do these steps once. After that, dock and play.")
    HelpStep(1, "Pair each pad in the system Bluetooth settings, or plug in a USB pad.")
    HelpStep(2, "Open Controllers and assign Controller 1 through Controller 4.")
    HelpStep(3, "Allow the status notification when setup asks for it.")
    HelpStep(4, "Dock the handheld to the TV.")
    HelpStep(5, "Confirm that Dock Status shows Forwarding as On.")
    HelpBody(
        "You can reopen the guided setup later from Dock. Setup asks for the notification, " +
            "Automatic Forwarding, and the controller slots.",
    )
}

@Composable
internal fun ForwardingTopic() {
    HelpBody(
        "Automatic Forwarding starts when a display is connected and an assigned pad is present. " +
            "The app takes that pad and replays its buttons onto the built-in controller. " +
            "The game sees the Retroid pad.",
    )
    HelpBody(
        "Controllers 2, 3, and 4 appear as Dock Pad 2, Dock Pad 3, and Dock Pad 4. " +
            "Map those devices once in each emulator that you use for multiplayer.",
    )
    HelpBody(
        "TV Controller Mode chooses the layout while the picture is on the TV. " +
            "On uses the external pad. Off leaves the handheld buttons in control while the picture stays on the TV. " +
            "The same choice is on the status notification and the Quick Settings tile.",
    )
    HelpBody(
        "Map each emulator once to Retroid Pocket Controller for Player 1. " +
            "RP6 Dock Doctor forwards the pad. Emulator maps stay as you left them.",
    )
    HelpBody(
        "If every assigned pad disconnects while you are docked, the app may turn Bluetooth off and on. " +
            "Headphones and other pads drop for a moment. Turn off Enable RP6 Dock Doctor, " +
            "or turn off Automatic Forwarding, to stop that.",
    )
    HelpBody(
        "While forwarding is running, the external pad stays paired. Other apps stop seeing it as an input device. " +
            "That is how the game keeps listening to the built-in pad.",
    )
}
