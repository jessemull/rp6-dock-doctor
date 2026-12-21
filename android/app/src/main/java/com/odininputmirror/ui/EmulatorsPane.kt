package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun EmulatorsPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
    onToggleRelaunch: (String, Boolean) -> Unit = { _, _ -> },
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_emulators),
            stringResource(R.string.emulators_restart_chosen_emulators_when_you),
        )
        val (suggested, others) = dockPad.installedEmulators.partition { it.suggested }
        if (suggested.isEmpty()) {
            QuietStatus(stringResource(R.string.emulators_no_known_emulators_installed))
        } else {
            suggested.forEach { AutoCloseRows(it, dockPad, busy, onToggleEmulatorHook, onToggleRelaunch) }
        }
        if (others.isNotEmpty()) {
            SectionHeader(
                stringResource(R.string.emulators_other_apps),
                stringResource(R.string.emulators_other_apps_description),
            )
            others.forEach { AutoCloseRows(it, dockPad, busy, onToggleEmulatorHook, onToggleRelaunch) }
        }
    }
}

@Composable
private fun AutoCloseRows(
    app: EmulatorHookRow,
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
    onToggleRelaunch: (String, Boolean) -> Unit,
) {
    val closing = app.packageName in dockPad.hookPackageNames
    val enabled = dockPad.masterEnabled && !busy
    SettingRow(
        title = app.displayName,
        description = app.platforms.ifBlank { app.packageName },
        checked = closing,
        enabled = enabled,
        onCheckedChange = { onToggleEmulatorHook(app.packageName, it) },
    )
    if (closing) {
        SettingRow(
            title = stringResource(R.string.emulators_reopen_after_closing, app.displayName),
            description = stringResource(R.string.emulators_reopen_after_closing_description),
            checked = app.packageName in dockPad.relaunchPackageNames,
            enabled = enabled,
            onCheckedChange = { onToggleRelaunch(app.packageName, it) },
        )
    }
}
