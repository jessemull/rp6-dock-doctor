package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.odininputmirror.R

@Composable
internal fun ExtrasPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_extras),
            stringResource(R.string.extras_changes_while_docked_restored_when),
        )
        SettingsGroup {
            SettingRow(
                title = stringResource(R.string.extras_enable_extras),
                description = stringResource(R.string.extras_off_ignores_every_option_below),
                checked = dockPad.systemExtrasEnabled,
                enabled = dockPad.masterEnabled && !busy,
                onCheckedChange = onSystemExtrasMaster,
            )
        }
        val extras = dockPad.systemExtras.filterNot { it.advanced }
        if (extras.isNotEmpty()) {
            SettingsGroup {
                extras.forEachIndexed { index, extra ->
                    if (index > 0) SettingsGroupDivider()
                    val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
                    // Prefer which extras are selected anytime; Use Extras only gates applying them.
                    SettingRow(
                        title = title,
                        description = description,
                        checked = extra.id in dockPad.enabledSystemExtraIds,
                        enabled = dockPad.masterEnabled && !busy,
                        onCheckedChange = { onToggleSystemExtra(extra.id, it) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun extrasCopy(
    id: String,
    fallbackLabel: String,
    fallbackDescription: String,
): Pair<String, String> =
    when (id) {
        "gamepad_takeover" ->
            stringResource(R.string.extras_gamepad_takeover) to
                stringResource(R.string.extras_use_external_controllers_on_tv)
        "tv_landscape" ->
            stringResource(R.string.extras_landscape_mode) to
                stringResource(R.string.extras_enabled_when_docked_restored_when)
        "handheld_screen_dim" ->
            stringResource(R.string.extras_dim_screen) to stringResource(R.string.extras_shorter_timeout_on_the_pocket)
        "fan_performance" ->
            stringResource(R.string.extras_performance_fan_mode) to
                stringResource(R.string.extras_increase_fan_speed_while_docked)
        else -> fallbackLabel to fallbackDescription.let { if (it.endsWith(".")) it else "$it." }
    }
