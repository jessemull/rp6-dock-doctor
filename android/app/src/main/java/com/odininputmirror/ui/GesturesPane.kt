package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

/** What each gesture toggle does, in the order the rows are shown. */
internal class GestureActions(
    val onHomeAsBack: (Boolean) -> Unit,
    val onSelectL1Back: (Boolean) -> Unit,
    val onSelectR1Home: (Boolean) -> Unit,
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
            modifier = Modifier.testTag(TestIds.GESTURE_HOME_AS_BACK),
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_select_l1_back),
            description = stringResource(R.string.gestures_hold_select_and_l1),
            checked = mirror.selectL1Back,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onSelectL1Back,
            modifier = Modifier.testTag(TestIds.GESTURE_SELECT_L1),
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_select_r1_home),
            description = stringResource(R.string.gestures_hold_select_and_r1_for),
            checked = mirror.selectR1Home,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onSelectR1Home,
            modifier = Modifier.testTag(TestIds.GESTURE_SELECT_R1),
        )
        SettingsGroupDivider()
        SettingRow(
            title = stringResource(R.string.gestures_virtual_mouse),
            description = stringResource(R.string.gestures_l3_r3_toggles_cursor_mode),
            checked = mirror.virtualMouse,
            enabled = !mirror.busy,
            onCheckedChange = gestures.onVirtualMouse,
            modifier = Modifier.testTag(TestIds.GESTURE_VIRTUAL_MOUSE),
        )
    }
}
