package com.odininputmirror.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.notice

@Composable
internal fun ExtrasPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    problems: List<PackProblem>,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader(
            stringResource(R.string.app_rail_extras),
            stringResource(R.string.extras_changes_while_docked_restored_when),
        )
        problems.forEach { problem -> ExtrasProblem(problem) }
        SettingsGroup {
            SettingRow(
                title = stringResource(R.string.extras_enable_extras),
                description = stringResource(R.string.extras_off_ignores_every_option_below),
                checked = dockPad.systemExtrasEnabled,
                enabled = dockPad.masterEnabled && !busy,
                onCheckedChange = onSystemExtrasMaster,
                modifier = Modifier.testTag(TestIds.USE_EXTRAS),
            )
            dockPad.systemExtras.filterNot { it.advanced }.forEach { extra ->
                SettingsGroupDivider()
                val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
                // Prefer which extras are selected anytime; Use Extras only gates applying them.
                SettingRow(
                    title = title,
                    description = description,
                    checked = extra.id in dockPad.enabledSystemExtraIds,
                    enabled = dockPad.masterEnabled && !busy,
                    onCheckedChange = { onToggleSystemExtra(extra.id, it) },
                    modifier = Modifier.testTag(TestIds.extra(extra.id)),
                )
            }
        }
    }
}

// The notification's own words, for as long as the problem lasts.
@Composable
private fun ExtrasProblem(problem: PackProblem) {
    val (title, text) = problem.notice(LocalContext.current)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(title, color = MaterialTheme.colorScheme.error, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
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
        "fan_performance" ->
            stringResource(R.string.extras_performance_fan_mode) to
                stringResource(R.string.extras_increase_fan_speed_while_docked)
        else -> fallbackLabel to fallbackDescription.let { if (it.endsWith(".")) it else "$it." }
    }
