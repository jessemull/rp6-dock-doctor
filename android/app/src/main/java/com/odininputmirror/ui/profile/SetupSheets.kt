package com.odininputmirror.ui.profile

import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.ui.ControllerMenu
import com.odininputmirror.ui.ControllerMenuItem
import com.odininputmirror.ui.ControllerMenuLabel
import com.odininputmirror.ui.RowAction
import com.odininputmirror.ui.SelectBox
import com.odininputmirror.ui.TestIds
import com.odininputmirror.ui.theme.dockColors

private const val GRID_COLUMNS = 4
private val ROW_LABEL_WIDTH = 84.dp
private val ROW_LABEL_SIZE = 12.5.sp

internal const val DONE_CHOICE_TAG = "change:done"

internal fun choiceTag(target: RoleTarget): String = "change:${target.role.name}:${target.direction}"

internal const val PRESET_FIELD_TAG = "preset:field"

internal fun presetTag(index: Int): String = "$PRESET_FIELD_TAG:$index"

internal const val LAYOUT_FIELD_TAG = "layout:field"

/** One row of the change sheet: a kind of control, by [label], and the choices of that kind. */
private class ChoiceRow(
    @param:StringRes val label: Int,
    val choices: List<RoleTarget>,
)

/** The change sheet's rows, in the order they are listed. */
private val CHOICE_ROWS =
    listOf(
        ChoiceRow(
            R.string.controller_setup_row_face,
            wholeRoles(GamepadRole.A, GamepadRole.B, GamepadRole.X, GamepadRole.Y),
        ),
        ChoiceRow(
            R.string.controller_setup_row_shoulders,
            wholeRoles(
                GamepadRole.LEFTSHOULDER,
                GamepadRole.RIGHTSHOULDER,
                GamepadRole.LEFTTRIGGER,
                GamepadRole.RIGHTTRIGGER,
            ),
        ),
        ChoiceRow(
            R.string.controller_setup_row_dpad,
            wholeRoles(GamepadRole.DPUP, GamepadRole.DPDOWN, GamepadRole.DPLEFT, GamepadRole.DPRIGHT),
        ),
        ChoiceRow(
            R.string.controller_setup_name_left_stick,
            stickWays(GamepadRole.LEFTX, GamepadRole.LEFTY),
        ),
        ChoiceRow(
            R.string.controller_setup_name_right_stick,
            stickWays(GamepadRole.RIGHTX, GamepadRole.RIGHTY),
        ),
        ChoiceRow(
            R.string.controller_setup_row_system,
            wholeRoles(GamepadRole.BACK, GamepadRole.START, GamepadRole.SYSTEM_HOME, GamepadRole.SYSTEM_BACK),
        ),
        ChoiceRow(
            R.string.controller_setup_row_other,
            wholeRoles(GamepadRole.LEFTSTICK, GamepadRole.RIGHTSTICK, GamepadRole.M1, GamepadRole.M2),
        ),
    )

private fun wholeRoles(vararg roles: GamepadRole) = roles.map(::RoleTarget)

// Up, down, left, right; negative is up on a vertical axis and left on a horizontal one.
private fun stickWays(
    x: GamepadRole,
    y: GamepadRole,
) = listOf(RoleTarget(y, -1), RoleTarget(y, 1), RoleTarget(x, -1), RoleTarget(x, 1))

/**
 * What [from], a control or one direction of a stick, acts as: every choice at once, a labelled row per
 * kind of control, each by its short name, and the chosen one green and checked. A chooses, as often as
 * wanted; Done saves the choice and Cancel or B leaves it as it was. Reset chooses the control's own
 * cell, so Done puts it back to acting as itself.
 */
@Composable
internal fun ChangeSheet(
    from: RoleTarget,
    remap: RemapUiState,
    focus: FocusAnchor,
    onPick: (RoleTarget) -> Unit,
    onCancel: () -> Unit,
) {
    var current by remember(from) { mutableStateOf(remap.remaps.targetOf(from)) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .blocksTouches(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 740.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    choiceName(from),
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                RowAction(
                    stringResource(R.string.controller_setup_hint_cancel),
                    onCancel,
                    Modifier.testTag(TestIds.CHANGE_CANCEL),
                )
                RowAction(stringResource(R.string.controller_setup_reset), { current = from })
                RowAction(
                    stringResource(R.string.controller_setup_done),
                    { onPick(current) },
                    Modifier.testTag(DONE_CHOICE_TAG),
                )
            }
            Spacer(Modifier.height(12.dp))
            // As wide for its text at any system text size, so the longest label is never cut off.
            val labelWidth = ROW_LABEL_WIDTH * (with(LocalDensity.current) { ROW_LABEL_SIZE.toDp() } / 12.5.dp)
            val anchored = remember(from) { if (current in remap.choices) current else remap.choices.firstOrNull() }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CHOICE_ROWS.forEach { row ->
                    val line = row.choices.filter { it in remap.choices }
                    if (line.isEmpty()) return@forEach
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(row.label),
                            modifier = Modifier.width(labelWidth),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = ROW_LABEL_SIZE,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                        )
                        line.forEach { choice ->
                            SheetCell(
                                choice = choice,
                                selected = choice == current,
                                onClick = { current = choice },
                                modifier =
                                    (if (choice == anchored) Modifier.anchoredBy(focus) else Modifier)
                                        // Rows end at different columns, so without this Right leaves the row.
                                        .focusProperties { if (choice == line.last()) right = FocusRequester.Cancel }
                                        .testTag(choiceTag(choice))
                                        .weight(1f),
                            )
                        }
                        repeat(GRID_COLUMNS - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/**
 * A choice as its cell shows it, beside a label that already says which part of the pad it is on: the
 * mark to draw first, if any, and the text.
 */
@Composable
internal fun shortName(choice: RoleTarget): Pair<SlotIcon?, String> {
    val icon = SlotIcon.entries.first { RoleTarget(it.role, it.roleDirection) == choice }
    return when (icon) {
        SlotIcon.DPAD_UP, SlotIcon.LEFT_STICK_UP, SlotIcon.RIGHT_STICK_UP ->
            SlotIcon.DPAD_UP to stringResource(R.string.controller_setup_stick_up)
        SlotIcon.DPAD_DOWN, SlotIcon.LEFT_STICK_DOWN, SlotIcon.RIGHT_STICK_DOWN ->
            SlotIcon.DPAD_DOWN to stringResource(R.string.controller_setup_stick_down)
        SlotIcon.DPAD_LEFT, SlotIcon.LEFT_STICK_LEFT, SlotIcon.RIGHT_STICK_LEFT ->
            SlotIcon.DPAD_LEFT to stringResource(R.string.controller_setup_stick_left)
        SlotIcon.DPAD_RIGHT, SlotIcon.LEFT_STICK_RIGHT, SlotIcon.RIGHT_STICK_RIGHT ->
            SlotIcon.DPAD_RIGHT to stringResource(R.string.controller_setup_stick_right)
        SlotIcon.VIEW, SlotIcon.MENU, SlotIcon.SYSTEM_HOME, SlotIcon.SYSTEM_BACK -> null to roleName(icon.role)
        else -> null to badgeFor(icon)
    }
}

@Composable
private fun SheetCell(
    choice: RoleTarget,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val name = choiceName(choice)
    val (mark, text) = shortName(choice)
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
                            selected -> MaterialTheme.dockColors.statusGood
                            else -> MaterialTheme.colorScheme.outline
                        },
                    shape = shape,
                ).semantics {
                    contentDescription = name
                    this.selected = selected
                    role = Role.RadioButton
                }.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != null) KeyMark(mark, badgeFor(mark), MaterialTheme.dockColors.textMuted)
        Text(
            text,
            // The cell speaks its full name.
            modifier = Modifier.weight(1f).clearAndSetSemantics {},
            color = if (selected) MaterialTheme.dockColors.statusGood else MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.dockColors.statusGood,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** A preset: what applying it does to the remaps. */
internal class Preset(
    val title: String,
    val note: String,
    val remaps: Remaps,
    val kind: Kind,
) {
    enum class Kind { APPLY, KEEP }
}

/** Every preset, with [current] as Custom. */
@Composable
internal fun presets(current: Remaps): List<Preset> =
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
            stringResource(R.string.controller_setup_custom),
            stringResource(R.string.controller_setup_custom_note),
            current,
            Preset.Kind.KEEP,
        ),
    )

/** The preset [current] amounts to: one that applies exactly these remaps, or Custom. */
internal fun List<Preset>.matching(current: Remaps): Preset =
    firstOrNull { it.kind == Preset.Kind.APPLY && it.remaps == current } ?: last { it.kind == Preset.Kind.KEEP }

/** What the preset select needs from the screen: opening and closing it, and applying. */
internal class PresetActions(
    val onOpen: () -> Unit,
    val onApply: (Remaps) -> Unit,
    val onClose: () -> Unit,
)

/** One choice in a [LabeledSelect]'s menu. */
internal class SelectOption(
    val title: String,
    val note: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

/**
 * A select with what it chooses written in a lighter section at its start: [value] closed, and while
 * [open] a menu of [options] as wide as the whole select, the selected one checked.
 */
@Composable
internal fun LabeledSelect(
    label: String,
    value: String,
    options: List<SelectOption>,
    open: Boolean,
    focusable: Boolean,
    width: Dp,
    tag: String,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    requester: FocusRequester = remember { FocusRequester() },
) {
    val interaction = remember { MutableInteractionSource() }
    Box {
        SelectBox(
            label = value,
            muted = false,
            enabled = focusable,
            interaction = interaction,
            focusRequester = requester,
            onClick = { if (focusable) onOpen() },
            modifier =
                Modifier
                    .testTag(tag)
                    .width(width)
                    .focusProperties { canFocus = focusable },
            prefix = label,
        )
        if (open) {
            ControllerMenu(width = width, onDismiss = onClose, maxWidth = width) {
                options.forEachIndexed { index, option ->
                    ControllerMenuItem(
                        onClick = option.onClick,
                        modifier = Modifier.testTag("$tag:$index"),
                        focusFirst = option.selected,
                        selected = option.selected,
                    ) {
                        ControllerMenuLabel(option.title, option.selected, presence = null, note = option.note)
                    }
                }
            }
        }
    }
}

/**
 * The preset in force, under the drawing. The drawing changes only once one is chosen: A applies it,
 * and B or a tap outside closes the menu. Custom is offered only while the
 * remaps match no preset.
 */
@Composable
internal fun PresetSelect(
    current: Remaps,
    open: Boolean,
    focusable: Boolean,
    requester: FocusRequester,
    actions: PresetActions,
) {
    val all = presets(current)
    val inForce = all.matching(current)
    LabeledSelect(
        label = stringResource(R.string.controller_setup_preset),
        value = inForce.title,
        options =
            all.filter { it.kind != Preset.Kind.KEEP || it === inForce }.map { preset ->
                SelectOption(
                    title = preset.title,
                    note = preset.note,
                    selected = preset === inForce,
                    onClick = {
                        when (preset.kind) {
                            Preset.Kind.APPLY -> actions.onApply(preset.remaps)
                            Preset.Kind.KEEP -> actions.onClose()
                        }
                    },
                )
            },
        open = open,
        focusable = focusable,
        width = FIELD_WIDTH,
        tag = PRESET_FIELD_TAG,
        onOpen = actions.onOpen,
        onClose = actions.onClose,
        requester = requester,
    )
}

/** The drawing's layout, in the footer: A opens the layouts and A on one switches to it. */
@Composable
internal fun LayoutSelect(
    layout: PadLayout,
    focusable: Boolean,
    onLayout: (PadLayout) -> Unit,
    requester: FocusRequester = remember { FocusRequester() },
) {
    var open by remember { mutableStateOf(false) }
    val options =
        listOf(
            PadLayout.OFFSET to
                (R.string.controller_setup_layout_offset to R.string.controller_setup_layout_offset_note),
            PadLayout.SYMMETRIC to
                (R.string.controller_setup_layout_side_by_side to R.string.controller_setup_layout_side_by_side_note),
        ).map { (each, text) ->
            SelectOption(
                title = stringResource(text.first),
                note = stringResource(text.second),
                selected = each == layout,
                onClick = {
                    open = false
                    onLayout(each)
                },
            )
        }
    LabeledSelect(
        label = stringResource(R.string.controller_setup_layout),
        value = options.first { it.selected }.title,
        options = options,
        open = open,
        focusable = focusable,
        width = FIELD_WIDTH,
        tag = LAYOUT_FIELD_TAG,
        onOpen = { open = true },
        onClose = { open = false },
        requester = requester,
    )
}

// Both selects alike and compact; a longer value ends in an ellipsis rather than widening the select.
private val FIELD_WIDTH = 200.dp
