package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R
import com.odininputmirror.domain.model.PadMode

@Composable
internal fun DockPane(
    mirror: MirrorUiState,
    dockPad: DockPadSettingsUiState,
    onMaster: (Boolean) -> Unit,
    onAutoMirror: (Boolean) -> Unit,
    onTvPadMode: (Boolean) -> Unit,
    onOpenSetup: () -> Unit,
) {
    val preferTv =
        when (mirror.manualModeOverride ?: mirror.padMode) {
            PadMode.TvPad, PadMode.Pending -> true
            PadMode.Handheld -> false
            null -> mirror.docked
        }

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
            !mirror.autoMirrorEnabled ->
                StatusItem(
                    stringResource(R.string.dock_forwarding),
                    stringResource(R.string.dock_off),
                    StatusTone.Bad,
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
            mirror.localDevice == null -> stringResource(R.string.dock_connect_or_wake_the_built)
            !externalPresent -> stringResource(R.string.dock_assign_or_connect_an_external)
            !mirror.autoMirrorEnabled -> stringResource(R.string.dock_turn_on_automatic_forwarding_to)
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
        SettingRow(
            title = stringResource(R.string.dock_automatic_forwarding),
            description = stringResource(R.string.dock_when_docked_forward_the_assigned),
            checked = mirror.autoMirrorEnabled,
            enabled = !mirror.busy && dockPad.masterEnabled,
            onCheckedChange = onAutoMirror,
        )
        SettingRow(
            title = stringResource(R.string.dock_tv_controller_mode),
            description = stringResource(R.string.dock_on_uses_the_tv_layout),
            checked = !preferTv,
            enabled = dockPad.masterEnabled && !mirror.busy,
            onCheckedChange = { wantBuiltIn ->
                val wantTv = !wantBuiltIn
                if (wantTv != preferTv) onTvPadMode(wantTv)
            },
        )
    }
}
