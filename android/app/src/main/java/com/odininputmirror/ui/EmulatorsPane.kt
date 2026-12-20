package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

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
            stringResource(R.string.app_rail_emulators),
            stringResource(R.string.emulators_restart_chosen_emulators_when_you),
        )
        if (dockPad.installedEmulators.isEmpty()) {
            QuietStatus(stringResource(R.string.emulators_no_known_emulators_installed))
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
        SectionHeader(
            stringResource(R.string.emulators_timing),
            stringResource(R.string.emulators_wait_after_the_display_connects),
        )
        NumberValueRow(
            title = stringResource(R.string.emulators_on_connect_ms),
            description = stringResource(R.string.emulators_delay_after_the_display_connects),
            value = dockPad.connectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onConnectDebounce,
        )
        NumberValueRow(
            title = stringResource(R.string.emulators_on_disconnect_ms),
            description = stringResource(R.string.emulators_delay_after_the_display_disconnects),
            value = dockPad.disconnectDebounceMs,
            disabled = !dockPad.masterEnabled || busy,
            onChange = onDisconnectDebounce,
        )
    }
}
