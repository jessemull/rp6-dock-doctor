package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.odininputmirror.ui.theme.DockDoctorTheme

@Composable
private fun PanePreviewFrame(content: @Composable () -> Unit) {
    DockDoctorTheme {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            content()
        }
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun DockPanePreview() {
    PanePreviewFrame {
        DockPane(
            mirror = MirrorUiState(),
            dockPad = DockPadSettingsUiState(),
            onMaster = {},
            onDockController = {},
            onBackToMySetting = {},
            onOpenSetup = {},
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun GesturesPanePreview() {
    PanePreviewFrame {
        GesturesPane(
            mirror = MirrorUiState(),
            onHomeAsBack = {},
            onComboKill = {},
            onVirtualMouse = {},
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun ExtrasPanePreview() {
    PanePreviewFrame {
        ExtrasPane(
            dockPad = DockPadSettingsUiState(),
            busy = false,
            onSystemExtrasMaster = {},
            onToggleSystemExtra = { _, _ -> },
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun EmulatorsPanePreview() {
    PanePreviewFrame {
        EmulatorsPane(
            dockPad = DockPadSettingsUiState(),
            busy = false,
            onToggleEmulatorHook = { _, _ -> },
            onConnectDebounce = {},
            onDisconnectDebounce = {},
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun HelpPanePreview() {
    PanePreviewFrame { HelpPane() }
}

private const val PREVIEW_WIDTH_DP = 640
private const val PREVIEW_HEIGHT_DP = 360
