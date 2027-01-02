package com.odininputmirror.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.MirrorStateStore
import com.odininputmirror.R
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.domain.pack.ExtraNumber
import com.odininputmirror.notice

@Composable
internal fun ExtrasTab(
    state: SettingsUiState,
    busy: Boolean,
    settingsViewModel: SettingsViewModel,
) {
    val problems by MirrorStateStore.extrasProblems.collectAsStateWithLifecycle()
    ExtrasPane(
        dockPad = state.dockPad,
        busy = busy,
        problems = problems,
        onSystemExtrasMaster = settingsViewModel::setSystemExtrasEnabled,
        onToggleSystemExtra = settingsViewModel::toggleSystemExtra,
        onSystemExtraChoice = settingsViewModel::setSystemExtraChoice,
        onSystemExtraNumber = settingsViewModel::setSystemExtraNumber,
        saveFailures = state.saveFailures,
    )
}

@Composable
internal fun ExtrasPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    problems: List<PackProblem>,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
    onSystemExtraChoice: (String, String?) -> Unit,
    onSystemExtraNumber: (String, Int) -> Unit,
    // Counts saves that failed, so a number field goes back to the one that is stored.
    saveFailures: Int = 0,
) {
    val enabled = dockPad.masterEnabled && !busy
    val extras = dockPad.systemExtras.filterNot { it.advanced }
    val order =
        extras.flatMap { extra ->
            listOfNotNull(extra.id, dockPad.chosenOption(extra)?.number?.let { numberKey(extra.id) })
        }
    val stops = remember { mutableMapOf<String, FocusRequester>() }

    fun stop(key: String) = stops.getOrPut(key) { FocusRequester() }

    // The D-pad goes by distance, which skips a list between two full-width rows, or such a row between
    // two lists. So every row names the ones above and below it.
    fun Modifier.between(key: String): Modifier {
        val index = order.indexOf(key)
        return focusProperties {
            order.getOrNull(index - 1)?.let { up = stop(it) }
            order.getOrNull(index + 1)?.let { down = stop(it) }
        }
    }

    fun Modifier.inOrder(key: String) = between(key).focusRequester(stop(key))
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
                enabled = enabled,
                onCheckedChange = onSystemExtrasMaster,
                modifier = Modifier.testTag(TestIds.USE_EXTRAS),
            )
            extras.forEach { extra ->
                SettingsGroupDivider()
                val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
                // Prefer which extras are selected anytime; Use Extras only gates applying them.
                if (extra.options.isEmpty()) {
                    SettingRow(
                        title = title,
                        description = description,
                        checked = extra.id in dockPad.enabledSystemExtraIds,
                        enabled = enabled,
                        onCheckedChange = { onToggleSystemExtra(extra.id, it) },
                        modifier = Modifier.inOrder(extra.id).testTag(TestIds.extra(extra.id)),
                    )
                } else {
                    val chosen = dockPad.chosenOption(extra)
                    ActionRow(title = title, description = description, enabled = enabled) {
                        ExtraOptionSelect(
                            extraId = extra.id,
                            title = title,
                            options = dockPad.offeredOptions(extra),
                            chosen = chosen,
                            enabled = enabled,
                            onSelect = { onSystemExtraChoice(extra.id, it) },
                            modifier = Modifier.inOrder(extra.id),
                        )
                    }
                    chosen?.number?.let { range ->
                        SettingsGroupDivider()
                        ExtraNumberRow(
                            extraId = extra.id,
                            range = range,
                            value = dockPad.systemExtraNumbers[extra.id] ?: range.default,
                            enabled = enabled,
                            saveFailures = saveFailures,
                            onChange = { onSystemExtraNumber(extra.id, it) },
                            modifier = Modifier.between(numberKey(extra.id)),
                            fieldFocus = stop(numberKey(extra.id)),
                        )
                    }
                }
            }
        }
    }
}

// A fan speed is a percentage.
private const val NUMBER_STEP = 5L

// An extra's number row in the D-pad order.
private fun numberKey(extraId: String) = "$extraId:number"

// Only Fan has one, so the words are the fan's.
@Composable
private fun ExtraNumberRow(
    extraId: String,
    range: ExtraNumber,
    value: Int,
    enabled: Boolean,
    saveFailures: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier,
    fieldFocus: FocusRequester,
) = NumberValueRow(
    title = stringResource(R.string.extras_fan_speed),
    description = stringResource(R.string.extras_fan_speed_description, range.min, range.max),
    value = value.toLong(),
    disabled = !enabled,
    onChange = { onChange(it.toInt()) },
    tag = TestIds.extraNumber(extraId),
    modifier = modifier,
    fieldFocus = fieldFocus,
    maxDigits = range.max.toString().length,
    saveFailures = saveFailures,
    limits = NumberLimits(range.min.toLong(), range.max.toLong(), step = NUMBER_STEP, heldStep = NUMBER_STEP),
)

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
        "performance" ->
            stringResource(R.string.extras_performance) to stringResource(R.string.extras_performance_description)
        "fan" -> stringResource(R.string.extras_fan) to stringResource(R.string.extras_fan_description)
        "refresh_rate" ->
            stringResource(R.string.extras_refresh_rate) to stringResource(R.string.extras_refresh_rate_description)
        "charge_separation" ->
            stringResource(R.string.extras_charge_separation) to
                stringResource(R.string.extras_charge_separation_description)
        "stick_lights" ->
            stringResource(R.string.extras_stick_lights) to stringResource(R.string.extras_stick_lights_description)
        "vibration" ->
            stringResource(R.string.extras_vibration) to stringResource(R.string.extras_vibration_description)
        "do_not_disturb" ->
            stringResource(R.string.extras_do_not_disturb) to stringResource(R.string.extras_do_not_disturb_description)
        else -> fallbackLabel to fallbackDescription.let { if (it.endsWith(".")) it else "$it." }
    }
