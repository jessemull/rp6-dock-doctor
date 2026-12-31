package com.odininputmirror.ui

import android.os.Build
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.odininputmirror.R
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.ui.theme.dockColors

// The mirror screen's blocking notices: a device the app cannot run on, and settings written by a
// newer version.

@Composable
internal fun UnsupportedDeviceDialog(
    status: PrivilegedServiceStatus,
    actions: @Composable () -> Unit = {},
) {
    // No dismiss handler: the mirror cannot run here, so the notice stays put.
    Dialog(onDismissRequest = {}) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .padFaceKeys()
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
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
            actions()
        }
    }
}

/**
 * Share Report and Save Report for the notice that covers Settings, where they otherwise are. The
 * snackbar is behind it too, so what came of them is said here.
 */
@Composable
internal fun ReportActions(
    settings: SettingsUiState,
    onShare: () -> Unit,
    onSave: () -> Unit,
) {
    var saving by remember { mutableStateOf(false) }
    Spacer(Modifier.height(18.dp))
    settings.result?.takeIf { !settings.working }?.let { result ->
        Text(
            result,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color =
                if (settings.resultIsError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
    ) {
        RowAction(
            stringResource(R.string.settings_share_diagnostics),
            onClick = {
                saving = false
                onShare()
            },
            enabled = !settings.working,
            loading = settings.working && !saving,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RowAction(
                stringResource(R.string.settings_save_diagnostics),
                onClick = {
                    saving = true
                    onSave()
                },
                enabled = !settings.working,
                loading = settings.working && saving,
            )
        }
    }
}

@Composable
internal fun SettingsTooNewDialog(
    busy: Boolean,
    // Why the last reset failed. The snackbar is behind the dialog, so it is said here.
    error: String? = null,
    onReset: () -> Unit,
) {
    // No dismiss handler either: until a reset, nothing privileged runs on these settings.
    Dialog(onDismissRequest = {}) {
        Column(
            modifier =
                Modifier
                    .exposeTestIds()
                    .testTag(TestIds.DIALOG_SETTINGS_TOO_NEW)
                    .padFaceKeys()
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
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
            if (error != null && !busy) {
                Spacer(Modifier.height(12.dp))
                Text(
                    error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 14.sp,
                )
            }
            Spacer(Modifier.height(18.dp))
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(
                modifier =
                    Modifier
                        .testTag(TestIds.DIALOG_CONFIRM)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.error)
                        .border(
                            width = if (focused) 3.dp else 0.dp,
                            color = if (focused) MaterialTheme.dockColors.focus else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        ).focusGap(focused, ring = 3.dp, RoundedCornerShape(10.dp))
                        .clickable(
                            enabled = !busy,
                            role = Role.Button,
                            interactionSource = interaction,
                            indication = LocalIndication.current,
                            onClick = onReset,
                        ).padding(vertical = 12.dp),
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
                    // Read aloud when it changes to "Resetting…".
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onError,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
