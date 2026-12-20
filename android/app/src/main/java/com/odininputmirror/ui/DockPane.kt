package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.odininputmirror.domain.model.PadMode

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onAutoMirror: (Boolean) -> Unit,
    onTvPadMode: (Boolean) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val preferTv =
        when (mirror.manualModeOverride ?: mirror.padMode) {
            PadMode.TvPad, PadMode.Pending -> true
            PadMode.Handheld -> false
            null -> mirror.docked
        }

    val displayItem =
        if (mirror.docked) {
            StatusItem("Display", "Docked", StatusTone.Good)
        } else {
            StatusItem("Display", "Undocked", StatusTone.Off)
        }
    val mirrorItem =
        when {
            !dockPad.masterEnabled -> StatusItem("Forwarding", "Off", StatusTone.Off)
            mirror.enabled -> StatusItem("Forwarding", "On", StatusTone.Good)
            mirror.restartWaiting -> StatusItem("Forwarding", "Starting…", StatusTone.Wait)
            !mirror.autoMirrorEnabled -> StatusItem("Forwarding", "Off", StatusTone.Off)
            mirror.loading -> StatusItem("Forwarding", "Scanning…", StatusTone.Wait)
            else -> StatusItem("Forwarding", "Standby", StatusTone.Wait)
        }
    val externalPresent = !mirror.externalDevice?.path.isNullOrBlank()
    val padsItem =
        when {
            mirror.enabled -> StatusItem("Controllers", "Ready", StatusTone.Good)
            mirror.localDevice == null -> StatusItem("Controllers", "Need Built-In", StatusTone.Wait)
            !externalPresent -> StatusItem("Controllers", "Need External", StatusTone.Wait)
            mirror.restartWaiting -> StatusItem("Controllers", "Starting…", StatusTone.Wait)
            else -> StatusItem("Controllers", "Ready", StatusTone.Good)
        }
    val statusHint =
        when {
            mirror.loading -> "Scanning for controllers…"
            !dockPad.masterEnabled -> "Turn on RP6 Dock Doctor to run."
            mirror.enabled -> null
            mirror.restartWaiting -> "Forwarding will start automatically."
            mirror.localDevice == null -> "Connect or wake the built-in controller."
            !externalPresent -> "Assign or connect an external controller."
            !mirror.autoMirrorEnabled -> "Turn on automatic forwarding to start when docked."
            !mirror.docked -> "Dock to an external display when you are ready."
            else -> null
        }

    PaneColumn {
        SectionHeader("Setup", "First-run walkthrough for docking, notifications, and controllers.")
        ActionRow(
            title = "RP6 Dock Doctor Setup",
            description = "Re-open the guided setup anytime.",
        ) {
            RowAction("Setup", onClick = onOpenSetup, accent = true)
        }
        SectionHeader("Dock Status", statusHint)
        DockStatusCard(items = listOf(displayItem, mirrorItem, padsItem))
        SectionHeader("Dock Options", "Core controls for docked play.")
        SettingRow(
            title = "Enable RP6 Dock Doctor",
            description = "Toggle RP6 Dock Doctor on and off.",
            checked = dockPad.masterEnabled,
            enabled = !mirror.busy,
            onCheckedChange = onMaster,
        )
        SettingRow(
            title = "Automatic Forwarding",
            description = "When docked, forward the assigned controller to the built-in pad.",
            checked = mirror.autoMirrorEnabled,
            enabled = !mirror.busy && dockPad.masterEnabled,
            onCheckedChange = onAutoMirror,
        )
        SettingRow(
            title = "TV Controller Mode",
            description = "On uses the TV layout when docked. Off keeps handheld.",
            checked = preferTv,
            enabled = dockPad.masterEnabled && !mirror.busy,
            onCheckedChange = { wantTv ->
                if (wantTv != preferTv) onTvPadMode(wantTv)
            },
        )
    }
}
