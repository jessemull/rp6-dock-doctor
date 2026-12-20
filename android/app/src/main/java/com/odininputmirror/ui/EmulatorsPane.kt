package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun EmulatorsPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
    onConnectDebounce: (Long) -> Unit,
    onDisconnectDebounce: (Long) -> Unit,
) {
    PaneColumn {
        SectionHeader(
            "Emulators",
            "Restart chosen emulators when you dock or undock so they pick up the new controller layout. On force-stops the app. Off leaves it alone.",
        )
        if (dockPad.installedEmulators.isEmpty()) {
            QuietStatus("No known emulators installed.")
        } else {
            dockPad.installedEmulators.forEach { emu ->
                SettingRow(
                    title = emu.displayName,
                    description = emu.platforms,
                    checked = emu.packageName in dockPad.hookPackageNames,
                    enabled = dockPad.masterEnabled && !busy,
                    onCheckedChange = { onToggleEmulatorHook(emu.packageName, it) },
                )
            }
        }
        SectionHeader("Timing", "Wait after the display connects or disconnects before restarting emulators.")
        NumberValueRow(
            title = "On Connect (ms)",
            description = "Delay after the display connects.",
            value = dockPad.connectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onConnectDebounce,
        )
        NumberValueRow(
            title = "On Disconnect (ms)",
            description = "Delay after the display disconnects.",
            value = dockPad.disconnectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onDisconnectDebounce,
        )
    }
}
