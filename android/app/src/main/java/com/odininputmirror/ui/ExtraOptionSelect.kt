package com.odininputmirror.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.odininputmirror.R
import com.odininputmirror.domain.pack.ExtraOption
import com.odininputmirror.domain.pack.SystemExtraPack

/** The option [extra] is set to, or null when it matches the handheld. */
internal fun DockPadSettingsUiState.chosenOption(extra: SystemExtraPack): ExtraOption? =
    offeredOptions(extra).firstOrNull { it.id == systemExtraChoices[extra.id] }

internal fun DockPadSettingsUiState.offeredOptions(extra: SystemExtraPack): List<ExtraOption> =
    extra.options.filter { it.isOffered(systemExtraChoices) }

/** An extra's list: Match Handheld, which changes nothing, then each of [options]. */
@Composable
internal fun ExtraOptionSelect(
    extraId: String,
    title: String,
    options: List<ExtraOption>,
    chosen: ExtraOption?,
    enabled: Boolean,
    // Null for Match Handheld.
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focus = remember { FocusRequester() }
    var open by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // After the popup has left composition; asking while it is still attached loses focus to the rail.
    LaunchedEffect(refocus) {
        if (refocus) {
            withFrameNanos { }
            // requestFocus throws while the node is not attached; the D-pad still reaches it.
            runCatching { focus.requestFocus() }
            refocus = false
        }
    }
    val choices =
        listOf(null to stringResource(R.string.extras_match_handheld)) +
            options.map { it.id to extraOptionLabel(extraId, it) }
    Box(modifier = Modifier.width(ExtraSelectWidth)) {
        SelectBox(
            label = choices.first { it.first == chosen?.id }.second,
            muted = !enabled,
            enabled = enabled,
            interaction = interaction,
            focusRequester = focus,
            arrowDescription = stringResource(R.string.extras_open_option_list, title),
            modifier =
                modifier
                    .testTag(TestIds.extra(extraId))
                    .fillMaxWidth()
                    .onSizeChanged { widthPx = it.width },
            onClick = { if (enabled) open = true },
        )
        if (open && enabled) {
            val close = {
                open = false
                refocus = true
            }
            ControllerMenu(width = with(density) { widthPx.toDp() }, onDismiss = close) {
                choices.forEach { (id, label) ->
                    val selected = id == chosen?.id
                    ControllerMenuItem(
                        focusFirst = selected,
                        selected = selected,
                        modifier = Modifier.testTag(TestIds.extraOption(extraId, id ?: "match")),
                        onClick = {
                            close()
                            if (!selected) onSelect(id)
                        },
                    ) { ControllerMenuLabel(name = label, selected = selected, presence = null) }
                }
            }
        }
    }
}

// Retroid's own names for its modes.
@Composable
private fun extraOptionLabel(
    extraId: String,
    option: ExtraOption,
): String =
    when ("$extraId/${option.id}") {
        "performance/standard" -> stringResource(R.string.extras_performance_standard)
        "performance/performance" -> stringResource(R.string.extras_performance_performance)
        "performance/high" -> stringResource(R.string.extras_performance_high)
        "fan/off" -> stringResource(R.string.extras_fan_off)
        "fan/quiet" -> stringResource(R.string.extras_fan_quiet)
        "fan/smart" -> stringResource(R.string.extras_fan_smart)
        "fan/sport" -> stringResource(R.string.extras_fan_sport)
        "fan/customize" -> stringResource(R.string.extras_fan_customize)
        "refresh_rate/hz_60" -> stringResource(R.string.extras_refresh_rate_60)
        "refresh_rate/hz_120" -> stringResource(R.string.extras_refresh_rate_120)
        else -> option.label
    }

private val ExtraSelectWidth = 168.dp
