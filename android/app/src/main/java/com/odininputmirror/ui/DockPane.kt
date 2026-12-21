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
    val playingBuiltIn = (sessionChoice ?: mirror.dockController) == DockController.BuiltIn

    val displayItem =
        if (mirror.docked) {
            StatusItem(stringResource(R.string.dock_display), stringResource(R.string.dock_docked), StatusTone.Good)
        } else {
            StatusItem(stringResource(R.string.dock_display), stringResource(R.string.dock_undocked), StatusTone.Bad)
        }
    val mirrorItem =
        when {
            !dockPad.masterEnabled ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_off),
                    StatusTone.Bad,
                )
            mirror.enabled ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_on),
                    StatusTone.Good,
                )
            mirror.restartWaiting ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_starting),
                    StatusTone.Busy,
                )
            playingBuiltIn ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_off),
                    StatusTone.Off,
                )
            mirror.loading ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_scanning),
                    StatusTone.Busy,
                )
            else ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_standby),
                    StatusTone.Off,
                )
        }
    val externalPresent = !mirror.externalDevice?.path.isNullOrBlank()
    val padsItem =
        when {
            mirror.enabled ->
                StatusItem(
                    stringResource(R.string.app_rail_controllers),
                    stringResource(R.string.dock_controller_connected),
                    StatusTone.Good,
                )
            mirror.localDevice == null ->
                StatusItem(
                    stringResource(R.string.app_rail_controllers),
                    stringResource(R.string.dock_no_built_in_controller_detected),
                    StatusTone.Bad,
                )
            !externalPresent ->
                StatusItem(
                    stringResource(R.string.app_rail_controllers),
                    stringResource(R.string.dock_no_external_controller_detected),
                    StatusTone.Wait,
                )
            mirror.restartWaiting ->
                StatusItem(
                    stringResource(R.string.app_rail_controllers),
                    stringResource(R.string.dock_connecting),
                    StatusTone.Busy,
                )
            else ->
                StatusItem(
                    stringResource(R.string.app_rail_controllers),
                    stringResource(R.string.dock_controller_connected),
                    StatusTone.Good,
                )
        }
    val statusHint =
        when {
            mirror.loading -> stringResource(R.string.dock_scanning_for_controllers)
            !dockPad.masterEnabled -> stringResource(R.string.dock_turn_on_rp6_dock_doctor)
            mirror.enabled -> null
            mirror.restartWaiting -> stringResource(R.string.dock_forwarding_will_start_automatically)
            playingBuiltIn -> stringResource(R.string.dock_playing_with_the_retroid_s_buttons)
            mirror.localDevice == null -> stringResource(R.string.dock_connect_or_wake_the_built)
            !externalPresent -> stringResource(R.string.dock_assign_or_connect_an_external)
            !mirror.docked -> stringResource(R.string.dock_dock_to_an_external_display)
            else -> null
        }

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
        SectionHeader(stringResource(R.string.dock_dock_status), statusHint)
        DockStatusCard(items = listOf(displayItem, mirrorItem, padsItem))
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
