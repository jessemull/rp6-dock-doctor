package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.DockController

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onDockController: (DockController) -> Unit,
    onOpenSetup: () -> Unit,
    // Null where there is no system prompt to ask with (before Android 13, and in previews).
    onAddTile: (() -> Unit)? = null,
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.dock_status_heading),
            stringResource(R.string.dock_status_description),
        )
        DockStatusTable(dockStatus(mirror, dockPad.masterEnabled))
        SectionHeader(
            stringResource(R.string.dock_dock_options),
            stringResource(R.string.dock_core_controls_for_docked_play),
            spaced = true,
        )
        SettingsGroup {
            SettingRow(
                title = stringResource(R.string.dock_enable_rp6_dock_doctor),
                description = stringResource(R.string.dock_toggle_rp6_dock_doctor_on),
                checked = dockPad.masterEnabled,
                enabled = !mirror.busy,
                onCheckedChange = onMaster,
                modifier = Modifier.testTag(TestIds.MASTER),
            )
            SettingsGroupDivider()
            SettingRow(
                title = stringResource(R.string.dock_use_retroid_controls_when_docked),
                description = stringResource(R.string.dock_use_retroid_controls_when_docked_description),
                checked = mirror.dockController == DockController.BuiltIn,
                enabled = !mirror.busy && dockPad.masterEnabled,
                onCheckedChange = { useRetroid ->
                    onDockController(if (useRetroid) DockController.BuiltIn else DockController.External)
                },
                modifier = Modifier.testTag(TestIds.RETROID_CONTROLS),
            )
        }
        SectionHeader(
            stringResource(R.string.dock_dock_setup),
            stringResource(R.string.dock_first_run_walkthrough_for_docking),
            spaced = true,
        )
        SettingsGroup {
            ActionRow(
                title = stringResource(R.string.dock_rp6_dock_doctor_setup),
                description = stringResource(R.string.dock_re_open_the_guided_setup),
            ) {
                RowAction(
                    stringResource(R.string.dock_setup),
                    onClick = onOpenSetup,
                    modifier = Modifier.testTag(TestIds.OPEN_SETUP),
                )
            }
            if (onAddTile != null) {
                SettingsGroupDivider()
                ActionRow(
                    title = stringResource(R.string.dock_quick_settings_tile),
                    description = stringResource(R.string.dock_quick_settings_tile_description),
                ) {
                    RowAction(
                        stringResource(R.string.dock_add_tile),
                        onClick = onAddTile,
                        modifier = Modifier.testTag(TestIds.ADD_TILE),
                    )
                }
            }
        }
    }
}
