package com.odininputmirror.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.DockController

/** The Dock tab's one status sentence. The detail behind it is in Share Report. */
internal data class DockStatusLine(
    @StringRes val text: Int,
    val tone: StatusTone,
    val arg: String? = null,
)

internal fun dockStatusLine(
    mirror: MirrorUiState,
    masterEnabled: Boolean,
): DockStatusLine {
    val playing = mirror.sessionChoice.takeIf { mirror.inDockSession } ?: mirror.dockController
    val playingBuiltIn = playing == DockController.BuiltIn
    val external = mirror.externalDevice?.takeUnless { it.path.isBlank() }
    return when {
        mirror.loading -> DockStatusLine(R.string.dock_status_checking, StatusTone.Busy)
        !masterEnabled -> DockStatusLine(R.string.dock_status_off, StatusTone.Off)
        mirror.daemonIncompatible -> DockStatusLine(R.string.mirror_this_build_s_forwarding_daemon, StatusTone.Bad)
        mirror.enabled && mirror.playersTwoToFourOnly ->
            DockStatusLine(R.string.dock_status_players_two_to_four_only, StatusTone.Good)
        mirror.enabled ->
            if (external != null) {
                DockStatusLine(R.string.dock_status_playing_with, StatusTone.Good, external.name)
            } else {
                DockStatusLine(R.string.dock_status_playing_with_your_controller, StatusTone.Good)
            }
        mirror.restartWaiting -> DockStatusLine(R.string.dock_status_starting, StatusTone.Busy)
        !mirror.docked ->
            when {
                playingBuiltIn -> DockStatusLine(R.string.dock_status_ready_built_in, StatusTone.Good)
                external == null -> DockStatusLine(R.string.dock_status_connect_then_dock, StatusTone.Wait)
                else -> DockStatusLine(R.string.dock_status_ready, StatusTone.Good)
            }
        playingBuiltIn -> DockStatusLine(R.string.dock_status_playing_with_retroid, StatusTone.Good)
        mirror.localDevice == null -> DockStatusLine(R.string.dock_status_no_built_in, StatusTone.Bad)
        external == null -> DockStatusLine(R.string.dock_status_waiting_for_controller, StatusTone.Wait)
        else -> DockStatusLine(R.string.dock_status_starting, StatusTone.Busy)
    }
}

@Composable
internal fun DockStatusLineRow(line: DockStatusLine) {
    val text = if (line.arg != null) stringResource(line.text, line.arg) else stringResource(line.text)
    val tone = statusToneColor(line.tone)
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(tone),
        )
        Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
