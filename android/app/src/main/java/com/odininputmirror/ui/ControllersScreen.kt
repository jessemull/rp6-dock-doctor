package com.odininputmirror.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.odininputmirror.ui.theme.Palette

/**
 * P1–P4 assignment source of truth. Only listed pads participate once any slot is set.
 *
 * DEVICE-CHECK: assign two pads, leave a third connected, confirm it is not mirrored as an extra;
 * reorder and confirm Dock Pad slots follow.
 */
@Composable
fun ControllersScreen(
    viewModel: ControllersViewModel,
    onClose: () -> Unit,
    onOpenSetup: (() -> Unit)? = null,
) {
    BackHandler(onBack = onClose)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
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
            SettingsButton("Back", Palette.surface, onClose)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Player 1 mirrors onto the built-in pad. Players 2–4 become Dock Pads. " +
                "After you assign any slot, only listed pads are used.",
            color = Palette.textSecondary,
            fontSize = 13.sp,
        )
        if (onOpenSetup != null) {
            Spacer(Modifier.height(8.dp))
            SettingsButton("Set up Controllers wizard", Palette.surface, onClick = onOpenSetup)
        }
        if (state.error != null) {
            Spacer(Modifier.height(8.dp))
            Text(state.error!!, color = Palette.danger, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.rows.forEach { row ->
                ControllerSlotRowUi(
                    row = row,
                    enabled = !state.busy,
                    onPick = { viewModel.openPicker(row.index) },
                    onClear = { viewModel.clear(row.index) },
                    onMoveUp = { viewModel.move(row.index, -1) },
                    onMoveDown = { viewModel.move(row.index, 1) },
                )
            }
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
    onPick: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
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
                row.stableId.isBlank() -> "Empty — pick a connected pad"
                !row.connected -> "${row.displayName} (away)"
                else -> row.displayName
            },
            color = if (row.stableId.isBlank()) Palette.textMuted else Palette.textSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton("Pick", Palette.accentSoft, onPick)
            if (row.stableId.isNotBlank()) {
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
            Text("Assign $title", color = Palette.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
