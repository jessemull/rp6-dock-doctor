package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

/** What each gesture toggle does, in the order the rows are shown. */
internal class GestureActions(
    val onHomeAsBack: (Boolean) -> Unit,
    val onSelectL3Back: (Boolean) -> Unit,
    val onComboKill: (Boolean) -> Unit,
    val onVirtualMouse: (Boolean) -> Unit,
)

@Composable
internal fun GesturesPane(
    mirror: MirrorUiState,
    gestures: GestureActions,
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_gestures),
            stringResource(R.string.gestures_shortcuts_on_the_forwarded_controller),
        )
        GestureSettings(mirror, gestures)
    }
}

/** The gesture toggles, shared by the Gestures tab and the setup wizard. */
@Composable
internal fun GestureSettings(
    mirror: MirrorUiState,
    gestures: GestureActions,
) {
    SettingsGroup {
        SettingRow(
            title = stringResource(R.string.gestures_home_as_back),
            description = stringResource(R.string.gestures_external_home_is_used_as),
            checked = mirror.homeAsBack,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onHomeAsBack,
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_select_l3_back),
            description = stringResource(R.string.gestures_hold_select_and_l3),
            checked = mirror.selectL3Back,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onSelectL3Back,
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_select_start_exit),
            description = stringResource(R.string.gestures_hold_select_and_start_for),
            checked = mirror.comboHoldKillApp,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onComboKill,
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_virtual_mouse),
            description = stringResource(R.string.gestures_select_r3_toggles_cursor_mode),
            checked = mirror.virtualMouse,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onVirtualMouse,
        )
    }
}
