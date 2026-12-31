package com.odininputmirror.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.ui.theme.dockColors

/** A connected controller and the player it is. */
data class DockPlayer(
    val player: Int,
    val name: String,
)

/**
 * The connected controllers by the player each is: the ones in the Controllers slots, and, while
 * Controller 1 is left empty, the pad picked for it. With every slot empty, the others get the
 * numbers the daemon gives them. Pads of one model get the tags [distinctPadLabels] makes from
 * every connected pad.
 */
internal fun dockPlayers(
    slotIds: List<String>,
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
    startedExtras: List<ExtraPadSlot> = emptyList(),
): List<DockPlayer> {
    val externals = devices.filterNot { it.isInternal }
    val slots = ControllerSlots.normalize(slotIds)
    val found =
        slots
            .mapIndexedNotNull { index, id ->
                if (id.isBlank()) return@mapIndexedNotNull null
                externals.firstOrNull { it.isFavorite(id) }?.let { index + 1 to it }
            }.toMutableList()
    val picked = playerOne?.takeIf { slots[0].isBlank() && it.path.isNotBlank() && !it.isInternal }
    if (picked != null && found.none { it.second.path == picked.path }) found.add(0, 1 to picked)
    val local = devices.firstOrNull { it.isInternal }
    if (!ControllerSlots.isConfigured(slots) && picked != null && local != null) {
        SlotAssigner
            .assign(devices, local, picked, previousExtras = startedExtras)
            .extraPads
            .forEach { extra ->
                externals.firstOrNull { it.path == extra.source }?.let { found.add(extra.slot to it) }
            }
    }
    val labels =
        distinctPadLabels(
            (externals + found.map { it.second }).mapNotNull { pad ->
                pad.stableId?.let { it to pad.name }
            },
        )
    return found.map { (player, pad) -> DockPlayer(player, labels[pad.stableId] ?: pad.name) }
}

internal data class DockStatusRow(
    @StringRes val title: Int,
    @StringRes val label: Int,
    val tone: StatusTone,
    @StringRes val detail: Int,
    // Shown instead of [detail] when set, such as the controller's name.
    val detailText: String? = null,
    // Shown instead of both, one line each.
    val players: List<DockPlayer> = emptyList(),
)

/** The Dock tab's overall status, its one-sentence summary, and the Display, Forwarding and Controller rows. */
internal data class DockStatus(
    @StringRes val headline: Int,
    @StringRes val summary: Int,
    val tone: StatusTone,
    val display: DockStatusRow,
    val forwarding: DockStatusRow,
    val controller: DockStatusRow,
) {
    val rows get() = listOf(display, forwarding, controller)
}

internal fun dockStatus(
    mirror: MirrorUiState,
    masterEnabled: Boolean,
): DockStatus {
    val playing = mirror.sessionChoice.takeIf { mirror.inDockSession } ?: mirror.dockController
    val playingBuiltIn = playing == DockController.BuiltIn
    val externalName = mirror.externalDevice?.takeUnless { it.path.isBlank() }?.name
    // With the Retroid's controls playing, the Controller 1 pad is not a player.
    val players = mirror.dockPads.filterNot { playingBuiltIn && it.player == 1 }
    val externalPresent = externalName != null || players.isNotEmpty()
    val padsBesideBuiltIn = playingBuiltIn && mirror.enabled && mirror.playersTwoToFourOnly

    // A failed launch only matters while this dock still wants one.
    // The supervisor only launches when a pad for this dock is present, Player 1's or another.
    val startFailed = mirror.startFailed && mirror.docked && !playingBuiltIn && !mirror.enabled

    val display =
        if (mirror.loading) {
            DockStatusRow(
                R.string.dock_display,
                R.string.dock_scanning,
                StatusTone.Busy,
                R.string.dock_detail_checking_display,
            )
        } else if (mirror.docked) {
            DockStatusRow(
                R.string.dock_display,
                R.string.dock_docked,
                StatusTone.Good,
                R.string.dock_detail_tv_connected,
            )
        } else {
            DockStatusRow(R.string.dock_display, R.string.dock_undocked, StatusTone.Off, R.string.dock_detail_no_tv)
        }
    val forwarding =
        when {
            !masterEnabled ->
                DockStatusRow(R.string.dock_forwarding, R.string.dock_off, StatusTone.Bad, R.string.dock_detail_app_off)
            mirror.daemonIncompatible ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_off,
                    StatusTone.Bad,
                    R.string.dock_detail_cant_start,
                )
            padsBesideBuiltIn ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_on,
                    StatusTone.Good,
                    R.string.dock_detail_players_two_to_four,
                )
            mirror.enabled ->
                DockStatusRow(R.string.dock_forwarding, R.string.dock_on, StatusTone.Good, R.string.dock_detail_in_use)
            startFailed ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_off,
                    StatusTone.Bad,
                    R.string.dock_detail_start_failed,
                )
            mirror.restartWaiting ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_starting,
                    StatusTone.Busy,
                    R.string.dock_detail_starting,
                )
            playingBuiltIn ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_off,
                    StatusTone.Off,
                    R.string.dock_detail_retroid_controls,
                )
            mirror.loading ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_scanning,
                    StatusTone.Busy,
                    R.string.dock_detail_scanning,
                )
            else ->
                DockStatusRow(
                    R.string.dock_forwarding,
                    R.string.dock_standby,
                    StatusTone.Off,
                    if (mirror.docked) {
                        R.string.dock_detail_starts_when_ready
                    } else {
                        R.string.dock_detail_starts_when_docked
                    },
                )
        }
    val controller = controllerRow(mirror, externalName, players)
    // Ahead of everything else, loading included: ticks that fail publish no reading at all. The
    // two problems with their own words here keep them.
    val problem = mirror.problem.takeUnless { startFailed || (masterEnabled && mirror.daemonIncompatible) }
    val (headline, summary, tone) =
        when {
            problem != null -> Triple(R.string.dock_overall_problem, problem, StatusTone.Bad)
            mirror.loading -> Triple(R.string.dock_overall_checking, R.string.dock_summary_checking, StatusTone.Busy)
            !masterEnabled -> Triple(R.string.dock_overall_off, R.string.dock_summary_off, StatusTone.Off)
            mirror.daemonIncompatible ->
                Triple(R.string.dock_overall_problem, R.string.mirror_this_build_s_forwarding_daemon, StatusTone.Bad)
            padsBesideBuiltIn ->
                Triple(
                    R.string.dock_overall_retroid_controls,
                    R.string.dock_summary_retroid_controls_with_players,
                    StatusTone.Good,
                )
            mirror.enabled && mirror.playersTwoToFourOnly ->
                Triple(
                    R.string.dock_overall_players_two_to_four,
                    R.string.dock_summary_players_two_to_four,
                    StatusTone.Good,
                )
            mirror.enabled ->
                Triple(R.string.dock_overall_playing, R.string.dock_summary_playing, StatusTone.Good)
            startFailed ->
                Triple(R.string.dock_overall_problem, R.string.dock_summary_start_failed, StatusTone.Bad)
            mirror.restartWaiting ->
                Triple(R.string.dock_overall_starting, R.string.dock_summary_starting, StatusTone.Busy)
            playingBuiltIn && mirror.docked ->
                Triple(
                    R.string.dock_overall_retroid_controls,
                    // Only the setting is shown on this tab, so say when this dock alone was switched.
                    if (mirror.dockController == DockController.BuiltIn) {
                        R.string.dock_summary_retroid_controls
                    } else {
                        R.string.dock_summary_retroid_controls_this_dock
                    },
                    StatusTone.Good,
                )
            playingBuiltIn ->
                Triple(R.string.dock_overall_ready, R.string.dock_summary_ready_retroid, StatusTone.Off)
            mirror.localDevice == null ->
                Triple(R.string.dock_overall_retroid_not_found, R.string.dock_summary_retroid_not_found, StatusTone.Bad)
            !externalPresent ->
                Triple(R.string.dock_overall_no_controller, R.string.dock_summary_no_controller, StatusTone.Wait)
            !mirror.docked -> Triple(R.string.dock_overall_ready, R.string.dock_summary_ready, StatusTone.Off)
            else -> Triple(R.string.dock_overall_starting, R.string.dock_summary_starting, StatusTone.Busy)
        }
    return DockStatus(headline, summary, tone, display, forwarding, controller)
}

// Which player a controller is does not change the row's colour: any connected player counts.
private fun controllerRow(
    mirror: MirrorUiState,
    externalName: String?,
    players: List<DockPlayer>,
): DockStatusRow {
    fun row(
        @StringRes label: Int,
        tone: StatusTone,
        @StringRes detail: Int,
        detailText: String? = null,
    ) = DockStatusRow(R.string.dock_controller, label, tone, detail, detailText)

    fun connected(
        @StringRes detail: Int,
        detailText: String? = null,
    ) = row(R.string.dock_controller_connected, StatusTone.Good, detail, detailText).copy(players = players)

    val present = externalName != null || players.isNotEmpty()
    return when {
        mirror.enabled && mirror.playersTwoToFourOnly && players.isNotEmpty() ->
            connected(R.string.dock_detail_players_two_to_four)
        mirror.enabled && mirror.playersTwoToFourOnly ->
            row(R.string.dock_no_external_controller_detected, StatusTone.Wait, R.string.dock_detail_turn_on_controller)
        mirror.enabled -> connected(R.string.dock_detail_your_controller, externalName)
        mirror.loading -> row(R.string.dock_scanning, StatusTone.Busy, R.string.dock_detail_scanning)
        mirror.localDevice == null ->
            row(R.string.dock_no_built_in_controller_detected, StatusTone.Bad, R.string.dock_detail_retroid_not_found)
        !present ->
            row(R.string.dock_no_external_controller_detected, StatusTone.Wait, R.string.dock_detail_turn_on_controller)
        mirror.restartWaiting ->
            connected(R.string.dock_detail_your_controller, externalName)
                .copy(label = R.string.dock_connecting, tone = StatusTone.Busy)
        else -> connected(R.string.dock_detail_your_controller, externalName)
    }
}

// Below this width the detail column moves under each status.
private val WideTable = 460.dp
private val TitleColumn = 96.dp
internal val StatusColumn = 130.dp

@Composable
internal fun DockStatusTable(status: DockStatus) {
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape),
    ) {
        Column(
            modifier =
                Modifier
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(status.tone, 10.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(status.headline),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                    modifier = Modifier.testTag(stateTag("dock:headline", status.headline)),
                )
            }
            Text(
                stringResource(status.summary),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(start = 20.dp).testTag(stateTag("dock:summary", status.summary)),
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= WideTable
            Column {
                status.rows.forEach { row ->
                    SettingsGroupDivider()
                    StatusTableRow(row, wide)
                }
            }
        }
    }
}

@Composable
private fun StatusTableRow(
    row: DockStatusRow,
    wide: Boolean,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            stringResource(row.title),
            color = MaterialTheme.dockColors.textMuted,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            modifier = Modifier.width(TitleColumn),
        )
        if (wide) {
            StatusValue(row, Modifier.width(StatusColumn))
            StatusDetail(row, 13.sp, 16.sp, Modifier.weight(1f))
        } else {
            Column(modifier = Modifier.weight(1f)) {
                StatusValue(row)
                StatusDetail(row, 12.sp, 15.sp, Modifier.padding(start = 16.dp, top = 2.dp))
            }
        }
    }
}

@Composable
private fun StatusDetail(
    row: DockStatusRow,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
) {
    val lines =
        row.players.map { stringResource(R.string.dock_detail_player_pad, it.player, it.name) }.ifEmpty {
            listOf(row.detailText ?: stringResource(row.detail))
        }
    val tag = stateTag(stateTag("dock:detail", row.title), row.detail)
    Column(modifier = modifier.testTag(tag)) {
        lines.forEach { line ->
            Text(
                line,
                color = MaterialTheme.dockColors.textMuted,
                fontSize = fontSize,
                lineHeight = lineHeight,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatusValue(
    row: DockStatusRow,
    modifier: Modifier = Modifier,
) {
    val tag = stateTag(stateTag("dock:value", row.title), row.label)
    Row(modifier = modifier.testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(row.tone, 8.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(row.label),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
        )
    }
}

@Composable
internal fun StatusDot(
    tone: StatusTone,
    size: Dp,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(statusToneColor(tone)),
    )
}
