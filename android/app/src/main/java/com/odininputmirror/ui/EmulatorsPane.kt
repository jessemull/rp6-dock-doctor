package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun EmulatorsPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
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
    }
}
