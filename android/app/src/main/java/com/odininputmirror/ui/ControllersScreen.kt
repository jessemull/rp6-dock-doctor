package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.ui.theme.Palette

/**
 * P1–P4 assignment. Inline in the Players rail tab (or full-screen overlay).
 *
 * DEVICE-CHECK: assign two pads, leave a third connected, confirm it is not mirrored;
 * reorder and confirm Dock Pad slots follow.
 */
@Composable
fun ControllersScreen(
    viewModel: ControllersViewModel,
    onClose: (() -> Unit)? = null,
    onOpenSetup: (() -> Unit)? = null,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (embedded) Palette.screen else Palette.screen)
            .then(
                if (embedded) Modifier
                else Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
            )
            .padding(horizontal = if (embedded) 16.dp else 16.dp, vertical = if (embedded) 14.dp else 12.dp),
    ) {
        if (!embedded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Players",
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
        } else {
            SectionHeader("Players", "Player 1–4 assignment. Only listed pads are used after any slot is set.")
            Spacer(Modifier.height(4.dp))
        }
        Text(
            "Player 1 mirrors onto the built-in pad. Players 2–4 become Dock Pads.",
            color = Palette.textSecondary,
            fontSize = 13.sp,
        )
        if (onOpenSetup != null) {
            Spacer(Modifier.height(8.dp))
            SettingsButton("Dock Doctor setup", Palette.surface, onClick = onOpenSetup)
        }
        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.error!!, color = Palette.danger, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f, fill = embedded)
                .focusGroup()
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.rows.forEach { row ->
                ControllerSlotRowUi(
                    row = row,
                    enabled = !state.busy,
                    onSetOrChange = { viewModel.openPicker(row.index) },
                    onClear = { viewModel.clear(row.index) },
                    onMoveUp = { viewModel.move(row.index, -1) },
                    onMoveDown = { viewModel.move(row.index, 1) },
                )
            }
            QuietStatus("After any slot is set, unlisted connected pads are ignored.")
        }
    }

    val picking = state.pickingSlot
    if (picking != null) {
        ControllerPickerDialog(
            title = "Player ${picking + 1}",
            devices = state.connectedExternals,
            onPick = { viewModel.assign(picking, it) },
            onClose = { viewModel.dismissPicker() },
        )
    }
}

@Composable
private fun ControllerSlotRowUi(
    row: ControllerSlotRow,
    enabled: Boolean,
    onSetOrChange: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val empty = row.stableId.isBlank()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.surface)
            .padding(12.dp),
    ) {
        Text(row.playerLabel, color = Palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            text = when {
                empty -> "Empty — set a connected pad"
                !row.connected -> "${row.displayName} (away)"
                else -> row.displayName
            },
            color = if (empty) Palette.textMuted else Palette.textSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(
                if (empty) "Set Player ${row.index + 1}" else "Change",
                Palette.accentSoft,
                onSetOrChange,
            )
            if (!empty) {
                SettingsButton("Clear", Palette.surface, onClear)
            }
            if (row.canMoveUp) SettingsButton("Up", Palette.surface, onMoveUp)
            if (row.canMoveDown) SettingsButton("Down", Palette.surface, onMoveDown)
        }
    }
}

@Composable
private fun ControllerPickerDialog(
    title: String,
    devices: List<com.odininputmirror.domain.model.ControllerDevice>,
    onPick: (com.odininputmirror.domain.model.ControllerDevice) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen.copy(alpha = 0.96f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Set $title", color = Palette.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            SettingsButton("Cancel", Palette.surface, onClose)
        }
        Spacer(Modifier.height(12.dp))
        if (devices.isEmpty()) {
            Text("No external pads connected.", color = Palette.textMuted, fontSize = 13.sp)
        } else {
            devices.forEach { device ->
                Spacer(Modifier.height(8.dp))
                SettingsButton(device.name, Palette.surfaceRaised, { onPick(device) })
            }
        }
    }
}
