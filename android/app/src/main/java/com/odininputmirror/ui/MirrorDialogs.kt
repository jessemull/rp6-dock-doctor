package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.selectExternalController
import com.odininputmirror.ui.theme.dockColors

// The two modal surfaces of the mirror screen: the dead end for an unsupported device, and the
// picker for telling the app which pad is the built-in one when it cannot tell.

@Composable
internal fun UnsupportedDeviceDialog(status: PrivilegedServiceStatus) {
    // No dismiss handler: the mirror cannot run here, so the notice stays put.
    Dialog(onDismissRequest = {}) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A2230))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            val title =
                when (status) {
                    PrivilegedServiceStatus.AccessDenied -> stringResource(R.string.mirror_access_denied)
                    PrivilegedServiceStatus.Unresponsive -> stringResource(R.string.mirror_service_not_responding)
                    else -> stringResource(R.string.mirror_unsupported_device)
                }
            Text(title, color = MaterialTheme.colorScheme.error, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(12.dp))
            // "Your device doesn't have it" is plainly wrong on hardware that ships the service, so
            // each reason gets its own words.
            Text(
                status.userMessage(LocalContext.current),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
internal fun SettingsTooNewDialog(
    busy: Boolean,
    onReset: () -> Unit,
) {
    // No dismiss handler either: until a reset, nothing privileged runs on these settings.
    Dialog(onDismissRequest = {}) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A2230))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            Text(
                stringResource(R.string.mirror_settings_from_a_newer_version),
                color = MaterialTheme.colorScheme.error,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.mirror_a_newer_version_of_rp6),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.error)
                        .clickable(enabled = !busy, onClick = onReset)
                        .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (busy) {
                        stringResource(
                            R.string.mirror_resetting,
                        )
                    } else {
                        stringResource(R.string.mirror_reset_settings)
                    },
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
internal fun ControllerPicker(
    title: String,
    emptyMessage: String,
    devices: List<ControllerDevice>,
    selectedGuid: String?,
    // Matched too when given: a guid is only vendor:product, so two devices can share one (the RP5's
    // virtual mouse and a republished pad), and the guid alone would mark both as selected.
    selectedName: String? = null,
    // The pick's stable id, when it recorded one: the only thing that tells two pads of one model
    // apart, and that still finds the picked pad after the firmware twins or untwins it.
    selectedId: String? = null,
    // The internal picker includes the built-in pad. selectExternalController drops isInternal
    // devices, so that picker matches the saved guid directly instead.
    selectInternal: Boolean = false,
    // The picked device, or null for automatic. Devices without a guid cannot be saved as a pick.
    onSelect: (ControllerDevice?) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A2230))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(14.dp))
            Column(
                modifier =
                    Modifier
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                PickerOption(name = stringResource(R.string.mirror_automatic_detect), selected = selectedGuid == null) {
                    onSelect(null)
                }
                if (devices.isEmpty()) {
                    Text(
                        emptyMessage,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    // The same rule the mirror uses, so the tick is on the pad actually mirrored:
                    // by stable id first, guid and name only when no listed pad carries that id.
                    val picked =
                        selectedGuid?.let { guid ->
                            if (selectInternal) {
                                devices.firstOrNull { it.guid == guid }
                            } else {
                                devices.selectExternalController(null, guid, selectedName, manualId = selectedId)
                            }
                        }
                    devices.forEach { device ->
                        PickerOption(
                            name = device.name,
                            selected = picked != null && device == picked,
                        ) { if (device.guid.isNotEmpty()) onSelect(device) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PickerOption(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (focused) MaterialTheme.dockColors.focusBg else Color.Transparent)
                .clickable(interactionSource = interaction, indication = null) { onClick() }
                .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(
                        2.dp,
                        if (selected) MaterialTheme.dockColors.highlight else Color(0xFF5B6175),
                        CircleShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.dockColors.highlight))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            name,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
