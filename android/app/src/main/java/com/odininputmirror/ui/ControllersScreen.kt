package com.odininputmirror.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.ui.theme.dockColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where D-pad focus should land after a reorder recomposes the slot list. */
internal enum class SlotFocusTarget { Select, Up, Down }

internal data class PendingSlotFocus(
    val index: Int,
    val target: SlotFocusTarget,
)

/** Controller 1–4 assignment. Inline in the Controllers rail tab. */
@Composable
fun ControllersScreen(
    viewModel: ControllersViewModel,
    /** When false, skip the Controllers section header (wizard already explains the step). */
    showHeader: Boolean = true,
    /** Opens mapping for a player (1–4); null hides the Map button and the list prompt. */
    onMapButtons: ((Int) -> Unit)? = null,
    /** After a connected pad is assigned, ask whether to map it. Used by first-run setup. */
    promptToMap: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()
    val context = LocalContext.current
    var pendingFocus by remember { mutableStateOf<PendingSlotFocus?>(null) }
    var mapPromptPlayer by remember { mutableStateOf<Int?>(null) }
    var renaming by rememberSaveable(stateSaver = RenameTargetSaver) { mutableStateOf<RenameTarget?>(null) }
    val scope = rememberCoroutineScope()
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
                .padding(
                    start = if (showHeader) 24.dp else 0.dp,
                    end = if (showHeader) 24.dp else 0.dp,
                    top = if (showHeader) 15.dp else 0.dp,
                    bottom = if (showHeader) 20.dp else 0.dp,
                ),
    ) {
        if (showHeader) {
            SectionHeader(
                stringResource(R.string.app_rail_controllers),
                stringResource(R.string.controllers_choose_a_controller_for_each),
            )
        }

        InlineError(state.error)
        InlineError(
            stringResource(R.string.controllers_bluetooth_restart_failed).takeIf { state.bluetoothRestartFailed },
        )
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
                    color = MaterialTheme.dockColors.highlight,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 16.sp,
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
                        modifier = Modifier.testTag(TestIds.BLUETOOTH),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            }.onSuccess {
                                viewModel.bluetoothSettingsOpened()
                            }.onFailure {
                                com.odininputmirror.data.AppLog.w(
                                    CONTROLLERS_SCREEN_TAG,
                                    "Could not open Bluetooth settings",
                                    it,
                                )
                                viewModel.bluetoothSettingsFailed()
                            }
                        },
                    )
                }
                if (onMapButtons != null) {
                    val mapPlayer = firstMappablePlayer(state)
                    SettingsGroupDivider()
                    ActionRow(
                        title = stringResource(R.string.controllers_map_buttons_title),
                        description = stringResource(R.string.controllers_map_buttons_description),
                    ) {
                        RowAction(
                            label = stringResource(R.string.controllers_map_buttons_action),
                            enabled = mapPlayer != null && !state.busy,
                            onClick = { mapPlayer?.let(onMapButtons) },
                            modifier = Modifier.testTag(TestIds.MAP_BUTTONS),
                        )
                    }
                }
                // Each card is given only what it shows, so a button press redraws one card and not all four.
                val busy = state.busy
                state.rows.forEach { row ->
                    SettingsGroupDivider()
                    androidx.compose.runtime.key(row.index) {
                        val choices =
                            remember(row.index, state.rows, state.connectedExternals, state.awayPads) {
                                SlotChoices(
                                    connected = choicesForSlot(row.index, state.rows, state.connectedExternals),
                                    away = state.awayPads,
                                )
                            }
                        ControllerSlotCard(
                            row = row,
                            choices = choices,
                            padLabels = state.padLabels,
                            batteries = state.batteries,
                            pressedButton = state.pressedButton?.takeIf { it.isOn(row) },
                            busy = busy,
                            pendingFocus = pendingFocus,
                            onPendingFocusConsumed = { pendingFocus = null },
                            actions =
                                SlotActions(
                                    onSelectDevice = { device ->
                                        if (!busy) {
                                            if (device == null) {
                                                viewModel.clear(row.index)
                                            } else {
                                                viewModel.assign(row.index, device) {
                                                    val id = device.stableId
                                                    if (promptToMap && onMapButtons != null && id != null) {
                                                        scope.launch {
                                                            val mapped =
                                                                withContext(Dispatchers.IO) {
                                                                    viewModel.padHasUserMapping(id)
                                                                }
                                                            if (!mapped) mapPromptPlayer = row.index + 1
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onSelectAway = { pad -> if (!busy) viewModel.assign(row.index, pad) },
                                    onMoveUp = {
                                        if (!busy && row.canMoveUp) {
                                            pendingFocus = PendingSlotFocus(row.index - 1, SlotFocusTarget.Up)
                                            viewModel.move(row.index, -1)
                                        }
                                    },
                                    onMoveDown = {
                                        if (!busy && row.canMoveDown) {
                                            pendingFocus = PendingSlotFocus(row.index + 1, SlotFocusTarget.Down)
                                            viewModel.move(row.index, 1)
                                        }
                                    },
                                    onRename = { renaming = row.rename },
                                    onMapButtons = onMapButtons?.let { open -> { open(row.index + 1) } },
                                ),
                        )
                    }
                }
            }
        }
    }

    renaming?.let { target ->
        RenameDialog(
            target = target,
            onRename = { viewModel.padNames.rename(target, it) },
            onDismiss = { renaming = null },
        )
    }

    val promptPlayer = mapPromptPlayer
    if (promptPlayer != null && onMapButtons != null) {
        MapButtonsPrompt(
            onMap = {
                mapPromptPlayer = null
                onMapButtons(promptPlayer)
            },
            onNotNow = { mapPromptPlayer = null },
        )
    }
}

@Composable
private fun InlineError(text: String?) {
    if (text == null) return
    Spacer(Modifier.height(8.dp))
    Text(
        text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        fontSize = 13.sp,
    )
}

@Composable
private fun MapButtonsPrompt(
    onMap: () -> Unit,
    onNotNow: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Dialog(onDismissRequest = onNotNow) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.DIALOG_MAP_BUTTONS)
                    .padFaceKeys()
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                stringResource(R.string.setup_wizard_map_buttons),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.setup_wizard_map_buttons_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                SettingsButton(
                    stringResource(R.string.setup_wizard_not_now),
                    ButtonKind.Plain,
                    onClick = onNotNow,
                    modifier = Modifier.testTag(TestIds.DIALOG_CANCEL),
                )
                SettingsButton(
                    stringResource(R.string.setup_wizard_map),
                    ButtonKind.Primary,
                    onClick = onMap,
                    modifier = Modifier.testTag(TestIds.DIALOG_CONFIRM),
                )
            }
        }
    }
}

/** First connected pad that can be mapped: an assigned slot, or automatic Player 1. */
private fun firstMappablePlayer(state: ControllersUiState): Int? {
    state.rows
        .firstOrNull { it.stableId.isNotBlank() && it.connected }
        ?.index
        ?.plus(1)
        ?.let { return it }
    val slotOneEmpty =
        state.rows
            .firstOrNull()
            ?.stableId
            .isNullOrBlank()
    if (!slotOneEmpty) return null
    val usedElsewhere =
        state.rows
            .filter { it.index != 0 && it.stableId.isNotBlank() }
            .map { it.stableId }
    val automatic =
        state.connectedExternals.any { device ->
            usedElsewhere.none { device.isFavorite(it) }
        }
    return if (automatic) 1 else null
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

private const val CONTROLLERS_SCREEN_TAG = "ControllersScreen"
