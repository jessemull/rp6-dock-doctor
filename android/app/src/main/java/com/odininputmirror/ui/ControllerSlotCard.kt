package com.odininputmirror.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.data.PadBattery
import com.odininputmirror.data.ofPad
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.delay

/** What a slot's menu offers besides None: pads connected now, and paired pads that are off. */
internal data class SlotChoices(
    val connected: List<ControllerDevice>,
    val away: List<AwayPad>,
)

/** What a slot's controls do. Compared by value, so a card whose actions are the same is not redrawn. */
internal data class SlotActions(
    val onSelectDevice: (ControllerDevice?) -> Unit,
    val onSelectAway: (AwayPad) -> Unit,
    val onMoveUp: () -> Unit,
    val onMoveDown: () -> Unit,
    val onRename: () -> Unit,
    /** Null leaves the map button out. */
    val onMapButtons: (() -> Unit)? = null,
)

/** Whether this press came from the pad in [row]. */
internal fun PressedButton.isOn(row: ControllerSlotRow): Boolean =
    row.stableId.isNotBlank() && sameStableId(row.stableId, stableId)

@Composable
internal fun ControllerSlotCard(
    row: ControllerSlotRow,
    choices: SlotChoices,
    padLabels: Map<String, String>,
    batteries: Map<String, PadBattery>,
    pressedButton: PressedButton?,
    busy: Boolean,
    pendingFocus: PendingSlotFocus?,
    onPendingFocusConsumed: () -> Unit,
    actions: SlotActions,
) {
    val empty = row.stableId.isBlank()
    // Stays openable while empty if anything can be picked; a disabled select under focus drops to the rail.
    val canOpenSelect = !empty || choices.connected.isNotEmpty() || choices.away.isNotEmpty()
    val shape = RoundedCornerShape(6.dp)
    val selectInteraction = remember { MutableInteractionSource() }
    val selectFocused by selectInteraction.collectIsFocusedAsState()
    val upInteraction = remember { MutableInteractionSource() }
    val downInteraction = remember { MutableInteractionSource() }
    val renameInteraction = remember { MutableInteractionSource() }
    val mapInteraction = remember { MutableInteractionSource() }
    val upFocused by upInteraction.collectIsFocusedAsState()
    val downFocused by downInteraction.collectIsFocusedAsState()
    val renameFocused by renameInteraction.collectIsFocusedAsState()
    val mapFocused by mapInteraction.collectIsFocusedAsState()
    val rowChromeFocused = selectFocused || renameFocused || mapFocused || upFocused || downFocused
    val press = pressedButton?.takeIf { it.isOn(row) }
    val pressedAlpha = remember { Animatable(0f) }
    var showPressed by remember { mutableStateOf(false) }
    LaunchedEffect(press?.seq) {
        if (press != null) {
            showPressed = true
            pressedAlpha.snapTo(1f)
            delay(PRESS_SHOW_MS)
        }
        if (showPressed) pressedAlpha.animateTo(0f, tween(PRESS_FADE_MS))
        showPressed = false
    }
    val selectFocus = remember { FocusRequester() }
    val upFocus = remember { FocusRequester() }
    val downFocus = remember { FocusRequester() }
    var menuOpen by remember { mutableStateOf(false) }
    // The popup leaves with nothing to pick, without a dismiss, and must not come back by itself.
    CloseWithNothingToPick(canOpenSelect) { menuOpen = false }
    var refocusSelect by remember { mutableStateOf(false) }
    // After the popup has left composition; asking while it is still attached loses focus to the rail.
    LaunchedEffect(refocusSelect) {
        if (refocusSelect) {
            withFrameNanos { }
            // requestFocus throws while the node is not attached; the D-pad still reaches it.
            runCatching { selectFocus.requestFocus() }
            refocusSelect = false
        }
    }
    var selectWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    LaunchedEffect(pendingFocus, busy) {
        if (busy) return@LaunchedEffect
        val target = pendingFocus ?: return@LaunchedEffect
        if (target.index != row.index) return@LaunchedEffect
        val ok =
            runCatching {
                when (target.target) {
                    SlotFocusTarget.Select -> selectFocus.requestFocus()
                    SlotFocusTarget.Up -> upFocus.requestFocus()
                    SlotFocusTarget.Down -> downFocus.requestFocus()
                }
            }.getOrDefault(false)
        if (ok) onPendingFocusConsumed()
    }

    // Empty = no assignment. Assigned + present = connected (green). Assigned + missing =
    // away (amber): the slot still remembers that pad until the user clears it.
    val away = !empty && !row.connected
    val showPresence = !empty
    val battery = batteries.ofPad(row.stableId).takeIf { row.connected }
    val valueLabel =
        when {
            empty && !canOpenSelect -> stringResource(R.string.controllers_connect_a_controller_to_your)
            empty -> null
            else -> row.displayName
        }

    BoxWithConstraints(
        modifier =
            Modifier
                .testTag(TestIds.slot(row.index + 1))
                .fillMaxWidth()
                .clip(shape)
                .background(if (rowChromeFocused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(
                    width = if (rowChromeFocused) 2.dp else 1.dp,
                    color = if (rowChromeFocused) MaterialTheme.dockColors.focus else Color.Transparent,
                    shape = shape,
                ).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        val wide = maxWidth >= WideSlotRow
        val header: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.controllers_controller, row.index + 1),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                )
                if (battery != null) BatteryIcon(battery.percent, Modifier.padding(start = 8.dp))
                if (showPressed) {
                    PressedBadge(Modifier.padding(start = 8.dp).graphicsLayer { alpha = pressedAlpha.value })
                }
            }
            Spacer(Modifier.height(RowTextGap))
            Text(
                text =
                    if (row.index == 0) {
                        stringResource(R.string.controllers_plays_as_the_built_in)
                    } else {
                        stringResource(R.string.controllers_shows_up_in_emulators_as, row.index + 1)
                    },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
            )
        }
        val controls: @Composable (Modifier) -> Unit = { selectModifier ->
            Box(modifier = selectModifier) {
                SelectBox(
                    label = valueLabel ?: stringResource(R.string.controllers_choose_a_controller),
                    muted = !canOpenSelect || valueLabel == null,
                    enabled = canOpenSelect,
                    interaction = selectInteraction,
                    focusRequester = selectFocus,
                    presence = if (showPresence) (if (away) Presence.Away else Presence.Connected) else null,
                    modifier =
                        Modifier
                            .testTag(TestIds.slot(row.index + 1, "select"))
                            .fillMaxWidth()
                            .onSizeChanged { selectWidthPx = it.width },
                    onClick = { if (!busy && canOpenSelect) menuOpen = true },
                )
                if (menuOpen && canOpenSelect && !busy) {
                    val close = {
                        menuOpen = false
                        refocusSelect = true
                    }
                    ControllerMenu(
                        width = with(density) { selectWidthPx.toDp() },
                        onDismiss = close,
                    ) {
                        ControllerMenuItem(
                            modifier = Modifier.testTag(TestIds.MENU_NONE),
                            enabled = !empty,
                            focusFirst = !empty && !away && choices.connected.none { it.isFavorite(row.stableId) },
                            selected = empty,
                            onClick = {
                                close()
                                actions.onSelectDevice(null)
                            },
                        ) {
                            Text(
                                stringResource(R.string.controllers_none),
                                color =
                                    if (empty) {
                                        MaterialTheme.dockColors.textMuted
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 16.sp,
                            )
                        }
                        Box(
                            Modifier
                                .padding(vertical = 4.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outline),
                        )
                        if (away) {
                            ControllerMenuItem(
                                modifier = Modifier.testTag(TestIds.MENU_AWAY),
                                focusFirst = true,
                                selected = true,
                                onClick = close,
                            ) {
                                ControllerMenuLabel(
                                    name = row.displayName,
                                    selected = true,
                                    presence = Presence.Away,
                                )
                            }
                        }
                        choices.connected.forEachIndexed { index, device ->
                            val selected = device.isFavorite(row.stableId)
                            ControllerMenuItem(
                                // An empty slot's None cannot take focus, so the first pad does.
                                focusFirst = selected || (empty && index == 0),
                                selected = selected,
                                onClick = {
                                    close()
                                    if (!selected) actions.onSelectDevice(device)
                                },
                            ) {
                                ControllerMenuLabel(
                                    name = padLabels[device.stableId] ?: device.name,
                                    selected = selected,
                                    presence = Presence.Connected,
                                )
                            }
                        }
                        // Paired but off: still pickable, and it connects in the slot when turned on.
                        choices.away.forEachIndexed { index, pad ->
                            ControllerMenuItem(
                                modifier = Modifier.testTag(TestIds.MENU_AWAY),
                                focusFirst = empty && index == 0 && choices.connected.isEmpty(),
                                selected = false,
                                onClick = {
                                    close()
                                    actions.onSelectAway(pad)
                                },
                            ) {
                                ControllerMenuLabel(
                                    name = padLabels[pad.stableId] ?: pad.name,
                                    selected = false,
                                    presence = Presence.Away,
                                )
                            }
                        }
                    }
                }
            }
            NameAndMapButtons(row, busy, actions, renameInteraction, mapInteraction)
            ReorderArrow(
                player = row.index + 1,
                up = true,
                active = row.canMoveUp && !busy,
                focusRequester = upFocus,
                interaction = upInteraction,
                onClick = actions.onMoveUp,
            )
            ReorderArrow(
                player = row.index + 1,
                up = false,
                active = row.canMoveDown && !busy,
                focusRequester = downFocus,
                interaction = downInteraction,
                onClick = actions.onMoveDown,
            )
        }
        Column {
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) { header() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) { controls(Modifier.width(SlotSelectWidth)) }
                }
            } else {
                header()
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { controls(Modifier.weight(1f)) }
            }
        }
    }
}

private const val PRESS_SHOW_MS = 1_500L
private const val PRESS_FADE_MS = 250

/** Filled like an on toggle. */
@Composable
private fun PressedBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.controllers_pressed),
        color = MaterialTheme.colorScheme.onPrimary,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 12.sp,
        maxLines = 1,
        softWrap = false,
        modifier =
            modifier
                .layout { measurable, constraints ->
                    // Takes no height, centred on the title line, so the row never grows while it shows.
                    val placeable =
                        measurable.measure(
                            constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                        )
                    layout(placeable.width, 0) { placeable.place(0, -placeable.height / 2) }
                }.clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

// Below this width the select drops under the title instead of sitting beside it.
private val WideSlotRow = 560.dp
private val SlotSelectWidth = 216.dp

/**
 * Same raised chrome as the select (30dp, 6dp radius, border) so the row
 * reads as three aligned fields — select grows, arrows stay square.
 * Always focusable: dim when inactive, but never drop D-pad focus to the rail.
 */
@Composable
private fun ReorderArrow(
    player: Int,
    up: Boolean,
    active: Boolean,
    focusRequester: FocusRequester,
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
) {
    val focused by interaction.collectIsFocusedAsState()
    val color =
        when {
            !active -> MaterialTheme.dockColors.textMuted.copy(alpha = 0.35f)
            focused -> MaterialTheme.dockColors.focus
            else -> MaterialTheme.colorScheme.onSurface
        }
    val shape = RoundedCornerShape(6.dp)
    val label = stringResource(if (up) R.string.controllers_move_up else R.string.controllers_move_down, player)
    val part = if (up) "up" else "down"
    Box(
        modifier =
            Modifier
                .testTag(TestIds.slot(player, part))
                .size(30.dp)
                .focusRequester(focusRequester)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).clickable(
                    indication = null,
                    interactionSource = interaction,
                    role = Role.Button,
                    onClick = onClick,
                ).semantics {
                    contentDescription = label
                    if (!active) disabled()
                },
        contentAlignment = Alignment.Center,
    ) {
        FilledBlockArrow(up = up, color = color, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun NameAndMapButtons(
    row: ControllerSlotRow,
    busy: Boolean,
    actions: SlotActions,
    renameInteraction: MutableInteractionSource,
    mapInteraction: MutableInteractionSource,
) {
    val player = row.index + 1
    // Only the name is changed, so the controller can be off.
    SlotIconButton(
        icon = Icons.Outlined.Edit,
        label = stringResource(R.string.controllers_rename_open, player),
        active = row.rename != null && !busy,
        interaction = renameInteraction,
        modifier = Modifier.testTag(TestIds.slot(player, "rename")),
        onClick = actions.onRename,
    )
    if (actions.onMapButtons != null) {
        SlotIconButton(
            icon = Icons.Outlined.SportsEsports,
            label = stringResource(R.string.controllers_map_buttons_open, player),
            active = row.stableId.isNotBlank() && row.connected && !busy,
            interaction = mapInteraction,
            modifier = Modifier.testTag(TestIds.slot(player, "map")),
            onClick = actions.onMapButtons,
        )
    }
}

/** Rename or map. Same chrome as [ReorderArrow], and focusable while dimmed as it is. */
@Composable
private fun SlotIconButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    interaction: MutableInteractionSource,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val focused by interaction.collectIsFocusedAsState()
    val color =
        when {
            !active -> MaterialTheme.dockColors.textMuted.copy(alpha = 0.35f)
            focused -> MaterialTheme.dockColors.focus
            else -> MaterialTheme.colorScheme.onSurface
        }
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            modifier
                .size(30.dp)
                .clip(shape)
                .background(if (focused) MaterialTheme.dockColors.focusBg else MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) MaterialTheme.dockColors.focus else MaterialTheme.colorScheme.outline,
                    shape = shape,
                ).clickable(
                    indication = null,
                    interactionSource = interaction,
                    role = Role.Button,
                ) { if (active) onClick() }
                .semantics {
                    contentDescription = label
                    if (!active) disabled()
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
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
        val path =
            Path().apply {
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

@Composable
private fun CloseWithNothingToPick(
    canOpenSelect: Boolean,
    close: () -> Unit,
) {
    LaunchedEffect(canOpenSelect) { if (!canOpenSelect) close() }
}
