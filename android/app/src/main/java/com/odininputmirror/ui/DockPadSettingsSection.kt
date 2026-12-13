package com.odininputmirror.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.domain.pack.SystemExtraPack
import com.odininputmirror.ui.theme.Palette

@Composable
internal fun DockPadSettingsSection(
    state: DockPadSettingsUiState,
    onMasterEnabled: (Boolean) -> Unit,
    onConnectDebounce: (Long) -> Unit,
    onDisconnectDebounce: (Long) -> Unit,
    onRumbleEnabled: (Boolean) -> Unit,
    onRumbleStrength: (Int) -> Unit,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
    onToggleEmulatorHook: (String, Boolean) -> Unit,
    onTestRumble: () -> Unit,
    onMovePadPriorityUp: (String) -> Unit,
    onMovePadPriorityDown: (String) -> Unit,
) {
    SettingsSection(
        title = "Dock Pad Swap",
        description = "Master off stops mirroring and clears system overrides. Hooks run on TV pad enter/exit.",
    ) {
        SettingRow(
            title = "Master enable",
            description = "When off, the supervisor stands down completely (stock behavior).",
            checked = state.masterEnabled,
            enabled = !state.busy,
            onCheckedChange = onMasterEnabled,
        )
        Spacer(Modifier.height(10.dp))
        SettingRow(
            title = "System extras",
            description = "RP6 props/settings from the device pack (restored on undock).",
            checked = state.systemExtrasEnabled,
            enabled = !state.busy && state.masterEnabled,
            onCheckedChange = onSystemExtrasMaster,
        )
        state.systemExtras.forEach { extra ->
            Spacer(Modifier.height(8.dp))
            SettingRow(
                title = extra.label,
                description = extra.description,
                checked = extra.id in state.enabledSystemExtraIds,
                enabled = !state.busy && state.masterEnabled && state.systemExtrasEnabled,
                onCheckedChange = { onToggleSystemExtra(extra.id, it) },
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    SettingsSection(title = "Debounce", description = "Delay after display events before hooks react.") {
        DebounceStepperRow("Connect (ms)", state.connectDebounceMs, state.busy || !state.masterEnabled, 50L, onConnectDebounce)
        Spacer(Modifier.height(8.dp))
        DebounceStepperRow("Disconnect (ms)", state.disconnectDebounceMs, state.busy || !state.masterEnabled, 50L, onDisconnectDebounce)
    }

    Spacer(Modifier.height(16.dp))
    SettingsSection(title = "Pad priority", description = "Order for slot assignment (P1–P4).") {
        if (state.padPriorityLabels.isEmpty()) {
            SettingsHint("Connect external pads while docked to build the list.")
        } else {
            state.padPriorityLabels.forEach { entry ->
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(entry.label, color = Palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (entry.canMoveUp) SettingsButton("Up", Palette.surface, { onMovePadPriorityUp(entry.id) })
                    if (entry.canMoveDown) SettingsButton("Down", Palette.surface, { onMovePadPriorityDown(entry.id) })
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    SettingsSection(title = "Rumble", description = "Best-effort bridge; use test to verify fifo + daemon stub.") {
        SettingRow(
            title = "Rumble enabled",
            description = "While TV pad and mirror are running.",
            checked = state.rumbleEnabled,
            enabled = !state.busy && state.masterEnabled,
            onCheckedChange = onRumbleEnabled,
        )
        Spacer(Modifier.height(8.dp))
        StrengthStepperRow(state.rumbleStrength, !state.busy && state.masterEnabled && state.rumbleEnabled, onRumbleStrength)
        Spacer(Modifier.height(10.dp))
        SettingsButton("Test rumble on source", Palette.accentSoft, onTestRumble)
    }

    Spacer(Modifier.height(16.dp))
    SettingsSection(title = "Emulator hooks", description = "Force-stop on dock/undock when enabled.") {
        if (state.installedEmulators.isEmpty()) {
            SettingsHint("No emulator packs match installed apps.")
        } else {
            state.installedEmulators.forEach { emu ->
                Spacer(Modifier.height(8.dp))
                SettingRow(
                    title = emu.displayName,
                    description = emu.packageName,
                    checked = emu.packageName in state.hookPackageNames,
                    enabled = !state.busy && state.masterEnabled,
                    onCheckedChange = { onToggleEmulatorHook(emu.packageName, it) },
                )
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    SettingsSection(title = "Live status", description = "PadMode, slots, and last hook events.") {
        Text("Pad mode: ${state.padMode ?: "—"}", color = Palette.textSecondary, fontSize = 13.sp)
        state.slotSummary.forEach { SettingsHint(it) }
        state.hookEventLog.takeLast(8).forEach { SettingsHint(it) }
    }
}

data class DockPadSettingsUiState(
    val masterEnabled: Boolean = true,
    val systemExtrasEnabled: Boolean = false,
    val enabledSystemExtraIds: Set<String> = emptySet(),
    val systemExtras: List<SystemExtraPack> = emptyList(),
    val connectDebounceMs: Long = 300L,
    val disconnectDebounceMs: Long = 750L,
    val rumbleEnabled: Boolean = true,
    val rumbleStrength: Int = 100,
    val hookPackageNames: Set<String> = emptySet(),
    val installedEmulators: List<EmulatorHookRow> = emptyList(),
    val padPriorityLabels: List<PadPriorityRow> = emptyList(),
    val padMode: String? = null,
    val slotSummary: List<String> = emptyList(),
    val hookEventLog: List<String> = emptyList(),
    val busy: Boolean = false,
)

data class EmulatorHookRow(val displayName: String, val packageName: String)
data class PadPriorityRow(val id: String, val label: String, val canMoveUp: Boolean, val canMoveDown: Boolean)

@Composable
private fun SettingsHint(text: String) {
    Text(text, color = Palette.textMuted, fontSize = 12.sp)
}

@Composable
private fun DebounceStepperRow(
    title: String,
    valueMs: Long,
    disabled: Boolean,
    step: Long,
    onChange: (Long) -> Unit,
) {
    Row {
        Text(title, color = Palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        SettingsButton("-", Palette.surface, { if (!disabled) onChange((valueMs - step).coerceAtLeast(0L)) })
        Text("$valueMs", color = Palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        SettingsButton("+", Palette.surface, { if (!disabled) onChange(valueMs + step) })
    }
}

@Composable
private fun StrengthStepperRow(strength: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row {
        Text("Strength %", color = Palette.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        SettingsButton("-", Palette.surface, { if (enabled) onChange((strength - 10).coerceIn(0, 100)) })
        Text("$strength", color = Palette.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp))
        SettingsButton("+", Palette.surface, { if (enabled) onChange((strength + 10).coerceIn(0, 100)) })
    }
}