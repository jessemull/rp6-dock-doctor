package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.BuildConfig
import com.odininputmirror.ui.profile.AnchorFocus
import com.odininputmirror.ui.profile.FocusAnchor
import com.odininputmirror.ui.profile.anchoredBy
import com.odininputmirror.ui.theme.Palette

private data class HelpTopic(
    val id: String,
    val label: String,
)

private data class HelpGroup(
    val label: String,
    val topics: List<HelpTopic>,
)

private val helpGroups =
    listOf(
        HelpGroup(
            "Start",
            listOf(
                HelpTopic("about-app", "What This App Is"),
                HelpTopic("first-session", "First Session"),
                HelpTopic("forwarding", "How Forwarding Works"),
            ),
        ),
        HelpGroup(
            "Settings",
            listOf(
                HelpTopic("dock", "Dock Settings"),
                HelpTopic("controllers", "Controllers"),
                HelpTopic("gestures", "Gestures"),
                HelpTopic("extras", "Extras"),
                HelpTopic("emulators", "Emulators"),
                HelpTopic("settings", "Settings"),
            ),
        ),
        HelpGroup(
            "Use",
            listOf(
                HelpTopic("tasks", "Common Tasks"),
                HelpTopic("problems", "If Something Is Wrong"),
                HelpTopic("recovery", "Recovery and Uninstall"),
                HelpTopic("support", "About and Support"),
            ),
        ),
    )

private val helpTopics = helpGroups.flatMap { it.topics }.associateBy { it.id }

@Composable
internal fun HelpPane() {
    var topicId by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreTopicId by rememberSaveable { mutableStateOf<String?>(null) }
    val topic = topicId?.let { helpTopics[it] }

    if (topic == null) {
        HelpContents(
            restoreTopicId = restoreTopicId,
            onRestored = { restoreTopicId = null },
            onOpen = { id ->
                restoreTopicId = id
                topicId = id
            },
        )
    } else {
        HelpTopicPage(topic = topic, onBack = { topicId = null })
    }
}

@Composable
private fun HelpContents(
    restoreTopicId: String?,
    onRestored: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val restoreAnchor = remember { FocusAnchor() }
    AnchorFocus(restoreAnchor, key = restoreTopicId, enabled = restoreTopicId != null)
    HelpScrollColumn(spacing = 4.dp) {
        Text(
            "Help",
            color = Palette.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        helpGroups.forEachIndexed { index, group ->
            Column(
                modifier = Modifier.padding(top = if (index == 0) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(3.dp)
                                .height(16.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(Palette.accent),
                    )
                    Text(
                        group.label,
                        color = Palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                group.topics.forEach { topic ->
                    val restore = topic.id == restoreTopicId
                    HelpTopicRow(
                        label = topic.label,
                        anchor = if (restore) restoreAnchor else null,
                        onFocused = if (restore) onRestored else null,
                    ) { onOpen(topic.id) }
                }
            }
        }
    }
}

@Composable
private fun HelpTopicPage(
    topic: HelpTopic,
    onBack: () -> Unit,
) {
    val backAnchor = remember { FocusAnchor() }
    AnchorFocus(backAnchor, key = topic.id)
    BackHandler(onBack = onBack)
    HelpScrollColumn {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HelpBackArrow(onClick = onBack, anchor = backAnchor)
            Text(
                topic.label,
                color = Palette.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        when (topic.id) {
            "about-app" -> AboutAppTopic()
            "first-session" -> FirstSessionTopic()
            "forwarding" -> ForwardingTopic()
            "dock" -> DockSettingsTopic()
            "controllers" -> ControllersTopic()
            "gestures" -> GesturesTopic()
            "extras" -> ExtrasTopic()
            "emulators" -> EmulatorsTopic()
            "settings" -> SettingsTopic()
            "tasks" -> TasksTopic()
            "problems" -> ProblemsTopic()
            "recovery" -> RecoveryTopic()
            "support" -> SupportTopic()
        }
    }
}

@Composable
private fun HelpScrollColumn(
    spacing: Dp = 10.dp,
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    val context = LocalContext.current
    DisposableEffect(scroll) {
        val activity = context.findMainActivity()
        activity?.scrollConsumer = { delta -> scroll.dispatchRawDelta(delta) }
        onDispose {
            if (activity?.scrollConsumer != null) activity.scrollConsumer = null
        }
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .focusGroup()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
    }
}

@Composable
private fun AboutAppTopic() {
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
private fun FirstSessionTopic() {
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
private fun ForwardingTopic() {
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

@Composable
private fun DockSettingsTopic() {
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
private fun ControllersTopic() {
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
private fun GesturesTopic() {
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
private fun ExtrasTopic() {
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
private fun EmulatorsTopic() {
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
private fun SettingsTopic() {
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

@Composable
private fun RecoveryTopic() {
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
private fun TasksTopic() {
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
private fun ProblemsTopic() {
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
private fun SupportTopic() {
    HelpBody("Version ${BuildConfig.VERSION_NAME}.")
    HelpBody(
        "RP6 Dock Doctor is free software under the GNU General Public License v2.0. " +
            "It is a fork of Docking Enhancer by Ezequiel-CE.",
    )
    HelpBody(
        "If something breaks, clear the logs, reproduce the problem, then save or share diagnostics from Settings.",
    )
}

@Composable
private fun HelpBackArrow(
    onClick: () -> Unit,
    anchor: FocusAnchor,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier =
            Modifier
                .size(32.dp)
                .anchoredBy(anchor)
                .clip(CircleShape)
                .background(if (focused) Palette.focusBg else Palette.surface)
                .border(1.dp, if (focused) Palette.focus else Palette.border, CircleShape)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .focusable(interactionSource = interaction),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "Back",
            tint = if (focused) Palette.focus else Palette.textPrimary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun HelpTopicRow(
    label: String,
    anchor: FocusAnchor? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (anchor != null) Modifier.anchoredBy(anchor) else Modifier)
                .clip(shape)
                .background(if (focused) Palette.focusBg else Palette.surface)
                .border(1.dp, if (focused) Palette.focus else Palette.border, shape)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .focusable(interactionSource = interaction)
                .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (focused) Palette.focus else Palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
            contentDescription = null,
            tint = if (focused) Palette.focus else Palette.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun HelpBody(text: String) {
    Text(
        text,
        color = Palette.textSecondary,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
}

@Composable
private fun HelpSetting(
    title: String,
    body: String,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
    ) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.border),
        )
        Spacer(Modifier.height(10.dp))
        Text(title, color = Palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        HelpBody(body)
    }
}

@Composable
private fun HelpStep(
    number: Int,
    text: String,
) {
    HelpBody("$number. $text")
}
