package com.odininputmirror.ui

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.ui.theme.dockColors

/** Where D-pad focus should land after a reorder recomposes the slot list. */
private enum class SlotFocusTarget { Select, Up, Down }

private data class PendingSlotFocus(
    val index: Int,
    val target: SlotFocusTarget,
)

/** Controller 1–4 assignment. Inline in the Controllers rail tab. */
@Composable
fun ControllersScreen(
    viewModel: ControllersViewModel,
    onClose: (() -> Unit)? = null,
    embedded: Boolean = false,
    /** When false, skip the Controllers section header (wizard already explains the step). */
    showHeader: Boolean = true,
    /** Opens Test Buttons for a player (1–4); null hides the button. */
    onTestButtons: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (onClose != null) {
        BackHandler(onBack = onClose)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    val context = LocalContext.current
    var pendingFocus by remember { mutableStateOf<PendingSlotFocus?>(null) }
    val gamepad = LocalGamepadBridge.current
    RightStickScroll(gamepad, scroll)
    DisposableEffect(gamepad, viewModel) {
        gamepad.padPressListener = { device ->
            viewModel.identify(PressedPad(device.name, device.controllerNumber))
        }
        onDispose { gamepad.padPressListener = null }
    }
    val pressedUnassigned =
        state.pressedId
            ?.takeIf { id ->
                state.rows.none { it.stableId.isNotBlank() && sameStableId(it.stableId, id) }
            }?.let { id -> state.connectedExternals.firstOrNull { it.isFavorite(id) } }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .then(if (embedded) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                .then(
                    if (embedded) {
                        Modifier
                    } else {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    },
                ).padding(
                    start = if (showHeader) 24.dp else 0.dp,
                    end = if (showHeader) 24.dp else 0.dp,
                    top =
                        when {
                            !showHeader -> 0.dp
                            embedded -> 15.dp
                            else -> 12.dp
                        },
                    bottom =
                        when {
                            !showHeader -> 0.dp
                            embedded -> 20.dp
                            else -> 12.dp
                        },
                ),
    ) {
        if (!embedded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.app_rail_controllers),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (onClose != null) {
                    SettingsButton(stringResource(R.string.help_back), MaterialTheme.colorScheme.surface, onClose)
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (showHeader) {
            SectionHeader(
                stringResource(R.string.app_rail_controllers),
                stringResource(R.string.controllers_choose_a_controller_for_each),
            )
        }

        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.error!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        if (showHeader) {
            Spacer(Modifier.height(10.dp))
        }

        Column(
            modifier =
                Modifier
                    .weight(1f, fill = true)
                    .focusGroup()
                    .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pressedUnassigned != null) {
                Text(
                    stringResource(
                        R.string.controllers_you_pressed_it_is_not,
                        state.padLabels[pressedUnassigned.stableId] ?: pressedUnassigned.name,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            SettingsGroup {
                ActionRow(
                    title = stringResource(R.string.help_settings_connect_controllers),
                    description =
                        stringResource(R.string.controllers_pair_or_power_them_on),
                ) {
                    RowAction(
                        label = stringResource(R.string.controllers_bluetooth),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            }.onFailure {
                                com.odininputmirror.data.AppLog.w(
                                    CONTROLLERS_SCREEN_TAG,
                                    "Could not open Bluetooth settings",
                                    it,
                                )
                            }
                        },
                    )
                }
                state.rows.forEach { row ->
                    SettingsGroupDivider()
                    androidx.compose.runtime.key(row.index) {
                        val choices = choicesForSlot(row.index, state.rows, state.connectedExternals)
                        // Keep selects focusable even when empty/busy — disabling under focus drops to rail.
                        val canOpenSelect = row.stableId.isNotBlank() || choices.isNotEmpty()
                        ControllerSlotCard(
                            row = row,
                            choices = choices,
                            padLabels = state.padLabels,
                            pressedId = state.pressedId,
                            busy = state.busy,
                            canOpenSelect = canOpenSelect,
                            pendingFocus = pendingFocus,
                            onPendingFocusConsumed = { pendingFocus = null },
                            onSelectDevice = { device ->
                                if (!state.busy) {
                                    if (device == null) {
                                        viewModel.clear(row.index)
                                    } else {
                                        viewModel.assign(row.index, device)
                                    }
                                }
                            },
                            onMoveUp = {
                                if (!state.busy && row.canMoveUp) {
                                    pendingFocus = PendingSlotFocus(row.index - 1, SlotFocusTarget.Up)
                                    viewModel.move(row.index, -1)
                                }
                            },
                            onMoveDown = {
                                if (!state.busy && row.canMoveDown) {
                                    pendingFocus = PendingSlotFocus(row.index + 1, SlotFocusTarget.Down)
                                    viewModel.move(row.index, 1)
                                }
                            },
                            onTestButtons = onTestButtons?.let { open -> { open(row.index + 1) } },
                        )
                    }
                }
            }
        }
    }
}

private fun choicesForSlot(
    slotIndex: Int,
    rows: List<ControllerSlotRow>,
    connected: List<ControllerDevice>,
): List<ControllerDevice> {
    val usedElsewhere =
        rows
            .filter { it.index != slotIndex && it.stableId.isNotBlank() }
            .map { it.stableId }
            .toSet()
    return connected.filter { device ->
        usedElsewhere.none { device.isFavorite(it) }
    }
}

@Composable
private fun ControllerSlotCard(
    row: ControllerSlotRow,
    choices: List<ControllerDevice>,
    padLabels: Map<String, String>,
    pressedId: String?,
    busy: Boolean,
    canOpenSelect: Boolean,
    pendingFocus: PendingSlotFocus?,
    onPendingFocusConsumed: () -> Unit,
    onSelectDevice: (ControllerDevice?) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTestButtons: (() -> Unit)? = null,
) {
    val empty = row.stableId.isBlank()
    val shape = RoundedCornerShape(6.dp)
    val selectInteraction = remember { MutableInteractionSource() }
    val selectFocused by selectInteraction.collectIsFocusedAsState()
    val upInteraction = remember { MutableInteractionSource() }
    val downInteraction = remember { MutableInteractionSource() }
    val upFocused by upInteraction.collectIsFocusedAsState()
    val downFocused by downInteraction.collectIsFocusedAsState()
    val rowChromeFocused = selectFocused || upFocused || downFocused
    val pressed = !row.stableId.isBlank() && sameStableId(row.stableId, pressedId)
    val selectFocus = remember { FocusRequester() }
    val upFocus = remember { FocusRequester() }
    val downFocus = remember { FocusRequester() }
    var menuOpen by remember { mutableStateOf(false) }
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
            }.isSuccess
        if (ok) onPendingFocusConsumed()
    }

    // Empty = no assignment. Assigned + present = connected (green). Assigned + missing =
    // away (amber): the slot still remembers that pad until the user clears it.
    val away = !empty && !row.connected
    val showPresence = !empty
    val valueLabel =
        when {
            empty && !canOpenSelect -> stringResource(R.string.controllers_connect_a_controller_to_your)
            empty -> null
            else -> row.displayName
        }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (rowChromeFocused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .border(
                    width = if (rowChromeFocused || pressed) 2.dp else 1.dp,
                    color =
                        when {
                            rowChromeFocused -> MaterialTheme.dockColors.focus
                            pressed -> MaterialTheme.colorScheme.primary
                            else -> Color.Transparent
                        },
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
                if (pressed) {
                    Text(
                        text = stringResource(R.string.controllers_you_pressed_this_controller),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 18.sp,
                    )
                }
            }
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
                val selectShape = RoundedCornerShape(6.dp)
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(30.dp)
                            .onSizeChanged { selectWidthPx = it.width }
                            .focusRequester(selectFocus)
                            .clip(selectShape)
                            .background(
                                if (selectFocused) {
                                    MaterialTheme.dockColors.focusBg
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ).border(
                                width = if (selectFocused) 2.dp else 1.dp,
                                color =
                                    if (selectFocused) {
                                        MaterialTheme.dockColors.focus
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                shape = selectShape,
                            )
                            // Always focusable (SettingRow pattern). Gate open in onClick.
                            .clickable(
                                indication = null,
                                interactionSource = selectInteraction,
                            ) {
                                if (!busy && canOpenSelect) menuOpen = true
                            }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showPresence) {
                        PresenceIndicator(
                            away = away,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                    Text(
                        text = valueLabel ?: stringResource(R.string.controllers_choose_a_controller),
                        color =
                            when {
                                !canOpenSelect -> MaterialTheme.dockColors.textMuted
                                valueLabel == null -> MaterialTheme.dockColors.textMuted
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = stringResource(R.string.controllers_open_pad_list),
                        tint =
                            if (canOpenSelect) {
                                if (selectFocused) {
                                    MaterialTheme.dockColors.focus
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            } else {
                                MaterialTheme.dockColors.textMuted
                            },
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen && canOpenSelect && !busy,
                    onDismissRequest = { menuOpen = false },
                    modifier =
                        Modifier
                            .then(
                                if (selectWidthPx > 0) {
                                    Modifier.width(with(density) { selectWidthPx.toDp() })
                                } else {
                                    Modifier
                                },
                            ).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)),
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.controllers_none),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onSelectDevice(null)
                        },
                        enabled = !busy && !empty,
                    )
                    if (away) {
                        DropdownMenuItem(
                            text = {
                                ControllerMenuLabel(
                                    name = row.displayName,
                                    selected = true,
                                    presence = Presence.Away,
                                )
                            },
                            onClick = { menuOpen = false },
                            enabled = !busy,
                        )
                    }
                    choices.forEach { device ->
                        val selected = device.isFavorite(row.stableId)
                        DropdownMenuItem(
                            text = {
                                ControllerMenuLabel(
                                    name = padLabels[device.stableId] ?: device.name,
                                    selected = selected,
                                    presence = Presence.Connected,
                                    pressed = device.isFavorite(pressedId),
                                )
                            },
                            onClick = {
                                menuOpen = false
                                if (!selected) onSelectDevice(device)
                            },
                            enabled = !busy,
                        )
                    }
                }
            }
            ReorderArrow(
                up = true,
                active = row.canMoveUp && !busy,
                focusRequester = upFocus,
                interaction = upInteraction,
                onClick = onMoveUp,
            )
            ReorderArrow(
                up = false,
                active = row.canMoveDown && !busy,
                focusRequester = downFocus,
                interaction = downInteraction,
                onClick = onMoveDown,
            )
        }
        Column {
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) { header() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
            if (!empty && onTestButtons != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val hint =
                        if (row.connected) {
                            R.string.controllers_test_buttons_hint
                        } else {
                            R.string.controllers_test_buttons_off
                        }
                    Text(
                        stringResource(hint),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f),
                    )
                    RowAction(
                        label = stringResource(R.string.controllers_test_buttons),
                        onClick = onTestButtons,
                        enabled = row.connected && !busy,
                    )
                }
            }
        }
    }
}

// Below this width the select drops under the title instead of sitting beside it.
private val WideSlotRow = 560.dp
private val SlotSelectWidth = 220.dp

private enum class Presence { Connected, Away }

@Composable
private fun ControllerMenuLabel(
    name: String,
    selected: Boolean,
    presence: Presence,
    pressed: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        PresenceIndicator(away = presence == Presence.Away)
        Text(
            name,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (pressed) {
            Text(
                stringResource(R.string.controllers_pressed),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/** Green = assigned and online. Amber = assigned but offline (slot still remembers it). */
@Composable
private fun PresenceIndicator(
    away: Boolean,
    modifier: Modifier = Modifier,
) {
    val color = if (away) MaterialTheme.dockColors.statusWait else MaterialTheme.dockColors.statusGood
    Box(
        modifier =
            modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, color.copy(alpha = 0.45f), CircleShape),
    )
}

/**
 * Same raised chrome as the select (30dp, 6dp radius, border) so the row
 * reads as three aligned fields — select grows, arrows stay square.
 * Always focusable: dim when inactive, but never drop D-pad focus to the rail.
 */
@Composable
private fun ReorderArrow(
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
    Box(
        modifier =
            Modifier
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
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        FilledBlockArrow(up = up, color = color, modifier = Modifier.size(14.dp))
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

private const val CONTROLLERS_SCREEN_TAG = "ControllersScreen"
