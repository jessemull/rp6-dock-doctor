package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.odininputmirror.data.pack.AutoCloseApp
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
            onOpenSetup = {},
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun DockPanePlayersPreview() {
    PanePreviewFrame {
        DockPane(
            mirror =
                MirrorUiState(
                    loading = false,
                    docked = true,
                    enabled = true,
                    dockPads =
                        listOf(
                            DockPlayer(1, "Pad (B2:C3)"),
                            DockPlayer(2, "Pad (D4:E5)"),
                            DockPlayer(
                                3,
                                "A Wireless Controller With A Name Far Too Long To Fit On One Line Or Even On Two",
                            ),
                            DockPlayer(4, "Pad"),
                        ),
                ),
            dockPad = DockPadSettingsUiState(),
            onMaster = {},
            onDockController = {},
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
            dockPad =
                DockPadSettingsUiState(
                    hookPackageNames = setOf("com.retroarch.aarch64"),
                    autoCloseAppNames = listOf("com.retroarch.aarch64", "org.dolphinemu.dolphinemu"),
                    installedApps =
                        listOf(
                            AutoCloseApp("com.retroarch.aarch64", "RetroArch"),
                            AutoCloseApp("org.dolphinemu.dolphinemu", "Dolphin"),
                            AutoCloseApp("org.ppsspp.ppsspp", "PPSSPP"),
                        ),
                ),
            busy = false,
            onAddApp = {},
            onToggleApp = { _, _ -> },
            onRemoveApp = {},
        )
    }
}

@Preview(widthDp = PREVIEW_WIDTH_DP, heightDp = PREVIEW_HEIGHT_DP)
@Composable
internal fun HelpPanePreview() {
    PanePreviewFrame { HelpPane() }
}

private const val PREVIEW_WIDTH_DP = 640

// Tall enough that a pane is never cut off: the goldens show every row.
private const val PREVIEW_HEIGHT_DP = 1000
