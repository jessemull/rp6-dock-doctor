package com.odininputmirror.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.odininputmirror.R
import com.odininputmirror.domain.model.PrivilegedServiceStatus

// The mirror screen's blocking notices: a device the app cannot run on, and settings written by a
// newer version.

@Composable
internal fun UnsupportedDeviceDialog(status: PrivilegedServiceStatus) {
    // No dismiss handler: the mirror cannot run here, so the notice stays put.
    Dialog(onDismissRequest = {}) {
        Column(
            modifier =
                Modifier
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
