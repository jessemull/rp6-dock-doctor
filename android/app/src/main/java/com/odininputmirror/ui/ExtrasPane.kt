package com.odininputmirror.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun ExtrasPane(
    dockPad: DockPadSettingsUiState,
    busy: Boolean,
    onSystemExtrasMaster: (Boolean) -> Unit,
    onToggleSystemExtra: (String, Boolean) -> Unit,
) {
    PaneColumn {
        SectionHeader("Extras", "Changes while docked, restored when you undock.")
        SettingRow(
            title = "Enable Extras",
            description = "Off ignores every option below.",
            checked = dockPad.systemExtrasEnabled,
            enabled = dockPad.masterEnabled && !busy,
            onCheckedChange = onSystemExtrasMaster,
        )
        dockPad.systemExtras.forEach { extra ->
            val (title, description) = extrasCopy(extra.id, extra.label, extra.description)
            // Prefer which extras are selected anytime; Enable Extras only gates applying them.
            SettingRow(
                title = title,
                description = description,
                checked = extra.id in dockPad.enabledSystemExtraIds,
                enabled = dockPad.masterEnabled && !busy,
                onCheckedChange = { onToggleSystemExtra(extra.id, it) },
            )
        }
    }
}

private fun extrasCopy(
    id: String,
    fallbackLabel: String,
    fallbackDescription: String,
): Pair<String, String> =
    when (id) {
        "gamepad_takeover" ->
            "Gamepad Takeover" to "Use external controllers on TV instead of the built-in controls."
        "tv_landscape" ->
            "Landscape Mode" to "Enabled when docked, restored when undocked."
        "handheld_screen_dim" ->
            "Dim Screen" to "Shorter timeout on the pocket screen while docked."
        "fan_performance" ->
            "Performance Fan Mode" to "Increase fan speed while docked."
        else -> fallbackLabel to fallbackDescription.let { if (it.endsWith(".")) it else "$it." }
    }
