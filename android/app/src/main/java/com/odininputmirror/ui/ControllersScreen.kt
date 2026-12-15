package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.ui.theme.Palette

/**
 * Controller 1–4 assignment. Inline in the Controllers rail tab (or full-screen overlay).
 *
 * DEVICE-CHECK: assign two pads, leave a third connected, confirm it is not mirrored;
 * reorder and confirm Dock Pad slots follow.
 */
@Composable
fun ControllersScreen(
    viewModel: ControllersViewModel,
    onClose: (() -> Unit)? = null,
    embedded: Boolean = false,
) {
    if (onClose != null) {
        BackHandler(onBack = onClose)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    val context = LocalContext.current
    DisposableEffect(scroll) {
        val activity = context.findMainActivity()
        activity?.scrollConsumer = { delta -> scroll.dispatchRawDelta(delta) }
        onDispose {
            if (activity?.scrollConsumer != null) activity.scrollConsumer = null
        }
    }

    val noControllersConnected = state.connectedExternals.isEmpty()
    val headerHint = buildString {
        append("Assign connected controllers to Controller 1–4 and use the arrows to reorder. ")
        append("Controller 1 mirrors onto the built-in controller; 2–4 become Dock Controllers. ")
        append("After any slot is set, other connected controllers are ignored.")
        if (noControllersConnected) {
            append(" Connect an external controller to assign one.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen)
            .then(
                if (embedded) Modifier
                else Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            )
            .padding(horizontal = 16.dp, vertical = if (embedded) 14.dp else 12.dp),
    ) {
        if (!embedded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Controllers",
                    color = Palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (onClose != null) {
                    SettingsButton("Back", Palette.surface, onClose)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionHeader("Controllers", headerHint)

        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.error!!, color = Palette.danger, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .weight(1f, fill = embedded)
                .focusGroup()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.rows.forEach { row ->
                val choices = choicesForSlot(row.index, state.rows, state.connectedExternals)
                ControllerSlotCard(
                    row = row,
                    choices = choices,
                    enabled = !state.busy,
                    selectEnabled = !state.busy && (row.stableId.isNotBlank() || choices.isNotEmpty()),
                    onSelectDevice = { device ->
                        if (device == null) viewModel.clear(row.index)
                        else viewModel.assign(row.index, device)
                    },
                    onMoveUp = { viewModel.move(row.index, -1) },
                    onMoveDown = { viewModel.move(row.index, 1) },
                )
            }
        }
    }
}

private fun choicesForSlot(
    slotIndex: Int,
    rows: List<ControllerSlotRow>,
    connected: List<ControllerDevice>,
): List<ControllerDevice> {
    val usedElsewhere = rows
        .filter { it.index != slotIndex && it.stableId.isNotBlank() }
        .map { it.stableId }
        .toSet()
    return connected.filter { device ->
        val id = device.stableId ?: return@filter false
        id !in usedElsewhere
    }
}

@Composable
private fun ControllerSlotCard(
    row: ControllerSlotRow,
    choices: List<ControllerDevice>,
    enabled: Boolean,
    selectEnabled: Boolean,
    onSelectDevice: (ControllerDevice?) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val empty = row.stableId.isBlank()
    val shape = RoundedCornerShape(14.dp)
    val selectInteraction = remember { MutableInteractionSource() }
    val selectFocused by selectInteraction.collectIsFocusedAsState()
    val upInteraction = remember { MutableInteractionSource() }
    val downInteraction = remember { MutableInteractionSource() }
    val upFocused by upInteraction.collectIsFocusedAsState()
    val downFocused by downInteraction.collectIsFocusedAsState()
    val rowChromeFocused = selectFocused || upFocused || downFocused
    var menuOpen by remember { mutableStateOf(false) }
    var selectWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val valueLabel = when {
        empty && !selectEnabled -> "Connect another controller first..."
        empty -> null
        !row.connected -> "${row.displayName} (away)"
        else -> row.displayName
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clip(shape)
            .background(if (rowChromeFocused) Palette.focusBg else Palette.surface)
            .border(
                width = if (rowChromeFocused) 2.dp else 1.dp,
                color = if (rowChromeFocused) Palette.focus else Palette.border,
                shape = shape,
            )
            // Top is a hair tighter than bottom: title text still carries ascent
            // metrics even with includeFontPadding off.
            .padding(start = 16.dp, end = 16.dp, top = 11.dp, bottom = 13.dp),
    ) {
        Text(
            text = row.playerLabel,
            color = if (enabled) Palette.textPrimary else Palette.textMuted,
            style = TextStyle(
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 16.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            ),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .onSizeChanged { selectWidthPx = it.width }
                        .clip(RoundedCornerShape(8.dp))
                        .background(Palette.surfaceRaised)
                        .border(1.dp, Palette.borderStrong, RoundedCornerShape(8.dp))
                        .clickable(
                            enabled = selectEnabled,
                            indication = null,
                            interactionSource = selectInteraction,
                        ) { menuOpen = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = valueLabel ?: "Choose a controller...",
                        color = when {
                            !selectEnabled -> Palette.textMuted
                            valueLabel == null -> Palette.textMuted
                            else -> Palette.textPrimary
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = if (selectEnabled) Palette.textSecondary else Palette.textMuted,
                        modifier = Modifier.size(28.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen && selectEnabled,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier
                        .then(
                            if (selectWidthPx > 0) {
                                Modifier.width(with(density) { selectWidthPx.toDp() })
                            } else {
                                Modifier
                            },
                        )
                        .background(Palette.surfaceRaised, RoundedCornerShape(8.dp))
                        .border(1.dp, Palette.borderStrong, RoundedCornerShape(8.dp)),
                ) {
                    DropdownMenuItem(
                        text = {
                            Text("None", color = Palette.textSecondary, fontSize = 13.sp)
                        },
                        onClick = {
                            menuOpen = false
                            onSelectDevice(null)
                        },
                        enabled = enabled && !empty,
                    )
                    choices.forEach { device ->
                        val selected = device.stableId == row.stableId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    device.name,
                                    color = if (selected) Palette.accent else Palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                menuOpen = false
                                if (!selected) onSelectDevice(device)
                            },
                            enabled = enabled,
                        )
                    }
                }
            }
            ReorderArrow(
                up = true,
                enabled = enabled && row.canMoveUp,
                interaction = upInteraction,
                onClick = onMoveUp,
            )
            ReorderArrow(
                up = false,
                enabled = enabled && row.canMoveDown,
                interaction = downInteraction,
                onClick = onMoveDown,
            )
        }
    }
}

/**
 * Same raised chrome as the select (44dp, 8dp radius, border) so the row
 * reads as three aligned fields — select grows, arrows stay square.
 */
@Composable
private fun ReorderArrow(
    up: Boolean,
    enabled: Boolean,
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
) {
    val focused by interaction.collectIsFocusedAsState()
    val color = when {
        !enabled -> Palette.textMuted.copy(alpha = 0.35f)
        focused -> Palette.focus
        else -> Palette.textPrimary
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .background(Palette.surfaceRaised)
            .border(1.dp, Palette.borderStrong, shape)
            .focusProperties { canFocus = enabled }
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = interaction,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        FilledBlockArrow(up = up, color = color, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FilledBlockArrow(
    up: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Fill nearly edge-to-edge so the hit box doesn't look padded around the glyph.
        val path = Path().apply {
            if (up) {
                moveTo(w * 0.50f, h * 0.02f)
                lineTo(w * 0.98f, h * 0.44f)
                lineTo(w * 0.66f, h * 0.44f)
                lineTo(w * 0.66f, h * 0.98f)
                lineTo(w * 0.34f, h * 0.98f)
                lineTo(w * 0.34f, h * 0.44f)
                lineTo(w * 0.02f, h * 0.44f)
                close()
            } else {
                moveTo(w * 0.50f, h * 0.98f)
                lineTo(w * 0.98f, h * 0.56f)
                lineTo(w * 0.66f, h * 0.56f)
                lineTo(w * 0.66f, h * 0.02f)
                lineTo(w * 0.34f, h * 0.02f)
                lineTo(w * 0.34f, h * 0.56f)
                lineTo(w * 0.02f, h * 0.56f)
                close()
            }
        }
        drawPath(path, color = color)
    }
}
