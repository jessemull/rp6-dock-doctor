package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun GesturesPane(
    mirror: MirrorUiState,
    onHomeAsBack: (Boolean) -> Unit,
    onComboKill: (Boolean) -> Unit,
    onVirtualMouse: (Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_gestures),
            stringResource(R.string.gestures_shortcuts_on_the_forwarded_controller),
        )
        GestureSettings(mirror, onHomeAsBack, onComboKill, onVirtualMouse)
    }
}

/** The gesture toggles, shared by the Gestures tab and the setup wizard. */
@Composable
internal fun GestureSettings(
    mirror: MirrorUiState,
    onHomeAsBack: (Boolean) -> Unit,
    onComboKill: (Boolean) -> Unit,
    onVirtualMouse: (Boolean) -> Unit,
) {
    SettingsGroup {
        SettingRow(
            title = stringResource(R.string.gestures_home_as_back),
            description = stringResource(R.string.gestures_external_home_is_used_as),
            checked = mirror.homeAsBack,
            enabled = !mirror.busy,
            onCheckedChange = onHomeAsBack,
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_select_start_exit),
            description = stringResource(R.string.gestures_hold_select_and_start_for),
            checked = mirror.comboHoldKillApp,
            enabled = !mirror.busy,
            onCheckedChange = onComboKill,
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_virtual_mouse),
            description = stringResource(R.string.gestures_select_r3_toggles_cursor_mode),
            checked = mirror.virtualMouse,
            enabled = !mirror.busy,
            onCheckedChange = onVirtualMouse,
        )
    }
}
