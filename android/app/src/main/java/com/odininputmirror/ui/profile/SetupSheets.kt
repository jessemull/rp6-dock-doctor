package com.odininputmirror.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.ui.theme.dockColors

private const val GRID_COLUMNS = 4

internal const val MAP_BY_PRESSING_TAG = "change:map"

internal fun choiceTag(target: RoleTarget): String = "change:${target.role.name}:${target.direction}"

internal fun presetTag(index: Int): String = "preset:$index"

/**
 * What [role] acts as, every choice at once in a grid. A picks, B closes; picking the control itself
 * puts it back. The last cell maps the control by pressing it instead.
 */
@Composable
internal fun ChangeSheet(
    role: GamepadRole,
    remap: RemapUiState,
    focus: FocusAnchor,
    onPick: (RoleTarget) -> Unit,
    onMapByPressing: () -> Unit,
) {
    val current = remap.remaps.targetOf(role)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .padding(18.dp),
        ) {
            Text(
                stringResource(R.string.controller_setup_role_acts_as, roleName(role)),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.controller_setup_now_is, choiceName(current)),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 12.5.sp,
            )
            Spacer(Modifier.height(12.dp))
            val anchored = if (current in remap.choices) current else remap.choices.firstOrNull()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                remap.choices.chunked(GRID_COLUMNS).forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        line.forEach { choice ->
                            SheetCell(
                                text = choiceName(choice),
                                now = choice == current,
                                onClick = { onPick(choice) },
                                modifier =
                                    (if (choice == anchored) Modifier.anchoredBy(focus) else Modifier)
                                        .testTag(choiceTag(choice))
                                        .weight(1f),
                            )
                        }
                        repeat(GRID_COLUMNS - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                SheetCell(
                    text = stringResource(R.string.controller_setup_map_by_pressing),
                    now = false,
                    onClick = onMapByPressing,
                    modifier = Modifier.testTag(MAP_BY_PRESSING_TAG).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SheetCell(
    text: String,
    now: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier =
            modifier
                .height(32.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color =
                        when {
                            focused -> MaterialTheme.dockColors.focus
                            now -> MaterialTheme.dockColors.custom
                            else -> MaterialTheme.colorScheme.outline
                        },
                    shape = shape,
                ).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        if (now) {
            Text(
                stringResource(R.string.controller_setup_now),
                color = MaterialTheme.dockColors.custom,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** A preset: what applying it does to the remaps. */
private class Preset(
    val title: String,
    val note: String,
    val remaps: Remaps,
    val kind: Kind,
) {
    enum class Kind { APPLY, FACTORY, KEEP }
}

/**
 * The presets as cards. Focusing one previews it on the drawing without saving; A applies it. Factory
 * default also forgets Map All, so it asks for a second A first.
 */
@Composable
internal fun PresetCards(
    current: Remaps,
    focus: FocusAnchor,
    onPreview: (Remaps) -> Unit,
    onApply: (Remaps) -> Unit,
    onFactoryDefault: () -> Unit,
    onKeep: () -> Unit,
) {
    val presets =
        listOf(
            Preset(
                stringResource(R.string.controller_setup_preset_standard),
                stringResource(R.string.controller_setup_preset_standard_note),
                Remaps(),
                Preset.Kind.APPLY,
            ),
            Preset(
                stringResource(R.string.controller_setup_swap_a_b_x_y),
                stringResource(R.string.controller_setup_swap_note),
                Remaps.swapFaceButtons(),
                Preset.Kind.APPLY,
            ),
            Preset(
                stringResource(R.string.controller_setup_d_pad_as_stick),
                stringResource(R.string.controller_setup_d_pad_as_stick_note),
                Remaps.dpadAsLeftStick(),
                Preset.Kind.APPLY,
            ),
            Preset(
                stringResource(R.string.controller_setup_factory_default),
                stringResource(R.string.controller_setup_factory_default_note),
                Remaps(),
                Preset.Kind.FACTORY,
            ),
            Preset(
                stringResource(R.string.controller_setup_your_changes),
                stringResource(R.string.controller_setup_your_changes_note),
                current,
                Preset.Kind.KEEP,
            ),
        )
    var focused by remember { mutableStateOf(presets.lastIndex) }
    var confirming by remember { mutableStateOf(false) }
    Column {
        Text(
            stringResource(R.string.controller_setup_previewing, presets[focused].title),
            color = MaterialTheme.dockColors.textMuted,
            fontSize = 12.5.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEachIndexed { index, preset ->
                PresetCard(
                    title = preset.title,
                    note =
                        if (preset.kind == Preset.Kind.FACTORY && confirming) {
                            stringResource(R.string.controller_setup_factory_default_confirm)
                        } else {
                            preset.note
                        },
                    current = preset.kind == Preset.Kind.KEEP,
                    danger = preset.kind == Preset.Kind.FACTORY && confirming,
                    onFocus = {
                        focused = index
                        confirming = false
                        onPreview(preset.remaps)
                    },
                    onClick = {
                        when (preset.kind) {
                            Preset.Kind.APPLY -> onApply(preset.remaps)
                            Preset.Kind.KEEP -> onKeep()
                            Preset.Kind.FACTORY -> if (confirming) onFactoryDefault() else confirming = true
                        }
                    },
                    modifier =
                        (if (preset.kind == Preset.Kind.KEEP) Modifier.anchoredBy(focus) else Modifier)
                            .testTag(presetTag(index))
                            .weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PresetCard(
    title: String,
    note: String,
    current: Boolean,
    danger: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier =
            modifier
                .height(78.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surface)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color =
                        when {
                            danger -> MaterialTheme.colorScheme.error
                            focused -> MaterialTheme.dockColors.focus
                            else -> MaterialTheme.colorScheme.outline
                        },
                    shape = shape,
                ).clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                modifier = Modifier.weight(1f, fill = false),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            if (current) {
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.controller_setup_current),
                    color = MaterialTheme.dockColors.custom,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            note,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.dockColors.textMuted,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            maxLines = 2,
        )
    }
}
