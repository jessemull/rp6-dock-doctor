package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.isOwnVirtualDockPad
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.ui.theme.dockColors

/** One controller in the Built-In Controller menu; one that is [inUse] is listed but cannot be picked. */
internal data class BuiltInChoice(
    val device: ControllerDevice,
    val inUse: Boolean = false,
)

/**
 * What the Built-In Controller menu lists. A pad the daemon holds cannot be the Retroid's own controls,
 * so it is marked as in use; the Dock Pads the app itself creates for Players 2–4 are left out. With
 * nothing forwarded every pad can be picked, so a wrong automatic pick can always be corrected.
 */
internal fun builtInControllerChoices(
    devices: List<ControllerDevice>,
    forwardedPaths: List<String>,
): List<BuiltInChoice> =
    devices
        .filterNot { it.isOwnVirtualDockPad() }
        .map { BuiltInChoice(it, inUse = it.path in forwardedPaths) }

/**
 * Settings' Built-In Controller choice: Automatic, or one of the connected pads. A saved stable id
 * names one pad; a guid-only pick, from before ids were stored, shows the first pad with that guid.
 */
@Composable
internal fun BuiltInControllerSelect(
    choices: List<BuiltInChoice>,
    selectedGuid: String?,
    selectedId: String? = null,
    enabled: Boolean,
    // Names to show instead of the reported ones, by stable id.
    padLabels: Map<String, String> = emptyMap(),
    // The picked device, or null for automatic. Devices without a guid cannot be saved as a pick.
    onSelect: (ControllerDevice?) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focus = remember { FocusRequester() }
    var open by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    // After the popup has left composition; asking while it is still attached loses focus to the rail.
    LaunchedEffect(refocus) {
        if (refocus) {
            withFrameNanos { }
            // requestFocus throws while the node is not attached; the D-pad still reaches it.
            runCatching { focus.requestFocus() }
            refocus = false
        }
    }
    // A forwarded pad can share the built-in one's guid, so only those that can be picked are matched.
    val devices = choices.filterNot { it.inUse }.map { it.device }
    val picked =
        if (!selectedId.isNullOrBlank()) {
            devices.firstOrNull { sameStableId(it.stableId, selectedId) }
        } else {
            selectedGuid?.let { guid -> devices.firstOrNull { it.guid == guid } }
        }
    val label =
        when {
            selectedGuid == null -> stringResource(R.string.mirror_automatic_detect)
            picked != null -> padLabels[picked.stableId] ?: picked.name
            else -> stringResource(R.string.mirror_saved_built_in_controller)
        }
    Box(modifier = Modifier.width(BuiltInSelectWidth)) {
        SelectBox(
            label = label,
            muted = !enabled,
            enabled = enabled,
            interaction = interaction,
            focusRequester = focus,
            modifier = Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width },
            onClick = { if (enabled) open = true },
        )
        if (open && enabled) {
            val close = {
                open = false
                refocus = true
            }
            ControllerMenu(width = with(density) { widthPx.toDp() }, onDismiss = close) {
                ControllerMenuItem(
                    focusFirst = selectedGuid == null || picked == null,
                    selected = selectedGuid == null,
                    onClick = {
                        close()
                        if (selectedGuid != null) onSelect(null)
                    },
                ) {
                    ControllerMenuLabel(
                        name = stringResource(R.string.mirror_automatic_detect),
                        selected = selectedGuid == null,
                        presence = null,
                    )
                }
                Box(
                    Modifier
                        .padding(vertical = 4.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outline),
                )
                if (choices.isEmpty()) {
                    ControllerMenuItem(enabled = false, onClick = {}) {
                        Text(
                            stringResource(R.string.settings_no_controllers_detected),
                            color = MaterialTheme.dockColors.textMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 16.sp,
                        )
                    }
                }
                choices.forEach { (device, inUse) ->
                    val selected = device == picked
                    ControllerMenuItem(
                        enabled = !inUse && device.guid.isNotEmpty(),
                        focusFirst = selected,
                        selected = selected,
                        onClick = {
                            close()
                            if (!selected) onSelect(device)
                        },
                    ) {
                        ControllerMenuLabel(
                            name = padLabels[device.stableId] ?: device.name,
                            selected = selected,
                            presence = Presence.Connected,
                            note = if (inUse) stringResource(R.string.settings_built_in_in_use) else null,
                            muted = inUse,
                        )
                    }
                }
            }
        }
    }
}

private val BuiltInSelectWidth = 216.dp
