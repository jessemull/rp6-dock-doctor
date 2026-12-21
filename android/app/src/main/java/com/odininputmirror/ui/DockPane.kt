package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.DockController

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onDockController: (DockController) -> Unit,
    onBackToMySetting: () -> Unit,
    onOpenSetup: () -> Unit,
    // Null where there is no system prompt to ask with (before Android 13, and in previews).
    onAddTile: (() -> Unit)? = null,
) {
    val sessionChoice = mirror.sessionChoice.takeIf { mirror.inDockSession }

    PaneColumn {
        SectionHeader(
            stringResource(R.string.dock_dock_setup),
            stringResource(R.string.dock_first_run_walkthrough_for_docking),
        )
        ActionRow(
            title = stringResource(R.string.dock_rp6_dock_doctor_setup),
            description = stringResource(R.string.dock_re_open_the_guided_setup),
        ) {
            RowAction(stringResource(R.string.dock_setup), onClick = onOpenSetup, accent = true)
        }
        if (onAddTile != null) {
            ActionRow(
                title = stringResource(R.string.dock_quick_settings_tile),
                description = stringResource(R.string.dock_quick_settings_tile_description),
            ) {
                RowAction(stringResource(R.string.dock_add_tile), onClick = onAddTile)
            }
        }
        SectionHeader(stringResource(R.string.dock_dock_status))
        DockStatusLineRow(dockStatusLine(mirror, dockPad.masterEnabled))
        SectionHeader(
            stringResource(R.string.dock_dock_options),
            stringResource(R.string.dock_core_controls_for_docked_play),
        )
        SettingRow(
            title = stringResource(R.string.dock_enable_rp6_dock_doctor),
            description = stringResource(R.string.dock_toggle_rp6_dock_doctor_on),
            checked = dockPad.masterEnabled,
            enabled = !mirror.busy,
            onCheckedChange = onMaster,
        )
        val canChoose = !mirror.busy && dockPad.masterEnabled
        ActionRow(
            title = stringResource(R.string.dock_when_docked_play_with),
            description =
                stringResource(
                    if (mirror.dockController == DockController.External) {
                        R.string.dock_play_with_external_description
                    } else {
                        R.string.dock_play_with_built_in_description
                    },
                ),
        ) {
            RowAction(
                stringResource(R.string.mode_tv_pad),
                onClick = { onDockController(DockController.External) },
                enabled = canChoose,
                selected = mirror.dockController == DockController.External,
            )
            RowAction(
                stringResource(R.string.mode_handheld),
                onClick = { onDockController(DockController.BuiltIn) },
                enabled = canChoose,
                selected = mirror.dockController == DockController.BuiltIn,
            )
        }
        if (sessionChoice != null) {
            ActionRow(
                title =
                    stringResource(
                        R.string.dock_this_dock,
                        stringResource(
                            if (sessionChoice ==
                                DockController.External
                            ) {
                                R.string.mode_tv_pad
                            } else {
                                R.string.mode_handheld
                            },
                        ),
                    ),
                description = stringResource(R.string.dock_switched_for_this_dock),
            ) {
                RowAction(
                    stringResource(R.string.dock_back_to_my_setting),
                    onClick = onBackToMySetting,
                    enabled = !mirror.busy,
                )
            }
        }
    }
}
