package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun GesturesPane(
    mirror: MirrorUiState,
    onHomeAsBack: (Boolean) -> Unit,
    onComboKill: (Boolean) -> Unit,
    onVirtualMouse: (Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader("Gestures", "Shortcuts on the forwarded controller while forwarding is running.")
        SettingRow(
            title = "Home As Back",
            description = "External home is used as a back button.",
            checked = mirror.homeAsBack,
            enabled = !mirror.busy,
            onCheckedChange = onHomeAsBack,
        )
        SettingRow(
            title = "Select + Start Exit",
            description = "Hold select and start for 3 seconds to close an app.",
            checked = mirror.comboHoldKillApp,
            enabled = !mirror.busy,
            onCheckedChange = onComboKill,
        )
        SettingRow(
            title = "Virtual Mouse",
            description = "Select + R3 toggles cursor mode. Use the joystick to navigate and A/B to click.",
            checked = mirror.virtualMouse,
            enabled = !mirror.busy,
            onCheckedChange = onVirtualMouse,
        )
    }
}
