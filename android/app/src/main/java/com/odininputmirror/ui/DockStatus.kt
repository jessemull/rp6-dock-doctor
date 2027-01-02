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
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.ui.theme.dockColors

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
    val facts = DockFacts(mirror, masterEnabled)
    val (headline, summary, tone) = overall(facts)
    return DockStatus(
        headline,
        summary,
        tone,
        displayRow(mirror),
        forwardingRow(facts),
        controllerRow(facts),
    )
}

/** What the rows and the headline are decided from. */
private class DockFacts(
    val mirror: MirrorUiState,
    val masterEnabled: Boolean,
) {
    private val playing = mirror.sessionChoice.takeIf { mirror.inDockSession } ?: mirror.dockController
    val playingBuiltIn = playing == DockController.BuiltIn
    val externalName =
        mirror.externalDevice?.takeUnless { it.path.isBlank() }?.let { pad ->
            mirror.dockPads.firstOrNull { it.player == 1 }?.name ?: pad.name
        }

    // With the Retroid's controls playing, the Controller 1 pad is not a player.
    val players = mirror.dockPads.filterNot { playingBuiltIn && it.player == 1 }
    val externalPresent = externalName != null || players.isNotEmpty()
    val padsBesideBuiltIn = playingBuiltIn && mirror.enabled && mirror.playersTwoToFourOnly

    // A failed launch only matters while this dock still wants one.
    // The supervisor only launches when a pad for this dock is present, Player 1's or another.
    val startFailed = mirror.startFailed && mirror.docked && !playingBuiltIn && !mirror.enabled
}

private fun displayRow(mirror: MirrorUiState): DockStatusRow =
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

private fun forwardingRow(facts: DockFacts): DockStatusRow {
    val mirror = facts.mirror
    val (label, tone, detail) =
        when {
            !facts.masterEnabled -> Triple(R.string.dock_off, StatusTone.Bad, R.string.dock_detail_app_off)
            mirror.daemonIncompatible -> Triple(R.string.dock_off, StatusTone.Bad, R.string.dock_detail_cant_start)
            facts.padsBesideBuiltIn ->
                Triple(R.string.dock_on, StatusTone.Good, R.string.dock_detail_players_two_to_four)
            mirror.enabled -> Triple(R.string.dock_on, StatusTone.Good, R.string.dock_detail_in_use)
            facts.startFailed -> Triple(R.string.dock_off, StatusTone.Bad, R.string.dock_detail_start_failed)
            mirror.restartWaiting -> Triple(R.string.dock_starting, StatusTone.Busy, R.string.dock_detail_starting)
            facts.playingBuiltIn ->
                Triple(R.string.dock_off, StatusTone.Off, R.string.dock_detail_retroid_controls)
            mirror.loading -> Triple(R.string.dock_scanning, StatusTone.Busy, R.string.dock_detail_scanning)
            mirror.docked -> Triple(R.string.dock_standby, StatusTone.Off, R.string.dock_detail_starts_when_ready)
            else -> Triple(R.string.dock_standby, StatusTone.Off, R.string.dock_detail_starts_when_docked)
        }
    return DockStatusRow(R.string.dock_forwarding, label, tone, detail)
}

private fun overall(facts: DockFacts): Triple<Int, Int, StatusTone> {
    val mirror = facts.mirror
    // Ahead of everything else, loading included: ticks that fail publish no reading at all. The
    // two problems with their own words here keep them.
    val problem =
        mirror.problem.takeUnless { facts.startFailed || (facts.masterEnabled && mirror.daemonIncompatible) }
    return when {
        problem != null -> Triple(R.string.dock_overall_problem, problem, StatusTone.Bad)
        mirror.loading -> Triple(R.string.dock_overall_checking, R.string.dock_summary_checking, StatusTone.Busy)
        !facts.masterEnabled -> Triple(R.string.dock_overall_off, R.string.dock_summary_off, StatusTone.Off)
        mirror.daemonIncompatible ->
            Triple(R.string.dock_overall_problem, R.string.mirror_this_build_s_forwarding_daemon, StatusTone.Bad)
        facts.padsBesideBuiltIn ->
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
        else -> overallNotForwarding(facts)
    }
}

/** The headline when nothing is forwarded and nothing above it applies. */
private fun overallNotForwarding(facts: DockFacts): Triple<Int, Int, StatusTone> {
    val mirror = facts.mirror
    return when {
        facts.startFailed ->
            Triple(R.string.dock_overall_problem, R.string.dock_summary_start_failed, StatusTone.Bad)
        mirror.restartWaiting ->
            Triple(R.string.dock_overall_starting, R.string.dock_summary_starting, StatusTone.Busy)
        facts.playingBuiltIn && mirror.docked ->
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
        facts.playingBuiltIn ->
            Triple(R.string.dock_overall_ready, R.string.dock_summary_ready_retroid, StatusTone.Off)
        mirror.localDevice == null ->
            Triple(R.string.dock_overall_retroid_not_found, R.string.dock_summary_retroid_not_found, StatusTone.Bad)
        !facts.externalPresent ->
            Triple(R.string.dock_overall_no_controller, R.string.dock_summary_no_controller, StatusTone.Wait)
        !mirror.docked -> Triple(R.string.dock_overall_ready, R.string.dock_summary_ready, StatusTone.Off)
        else -> Triple(R.string.dock_overall_starting, R.string.dock_summary_starting, StatusTone.Busy)
    }
}

// Which player a controller is does not change the row's colour: any connected player counts.
private fun controllerRow(facts: DockFacts): DockStatusRow {
    val mirror = facts.mirror
    val externalName = facts.externalName
    val players = facts.players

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

    return when {
        mirror.enabled && mirror.playersTwoToFourOnly && players.isNotEmpty() ->
            connected(R.string.dock_detail_players_two_to_four)
        mirror.enabled && mirror.playersTwoToFourOnly ->
            row(R.string.dock_no_external_controller_detected, StatusTone.Wait, R.string.dock_detail_turn_on_controller)
        mirror.enabled -> connected(R.string.dock_detail_your_controller, externalName)
        mirror.loading -> row(R.string.dock_scanning, StatusTone.Busy, R.string.dock_detail_scanning)
        mirror.localDevice == null ->
            row(R.string.dock_no_built_in_controller_detected, StatusTone.Bad, R.string.dock_detail_retroid_not_found)
        !facts.externalPresent ->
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
private fun DockPlayer.line(): String {
    if (battery == null) return stringResource(R.string.dock_detail_player_pad, player, name)
    val percent = battery.percent ?: return stringResource(R.string.dock_detail_player_pad_no_battery, player, name)
    return stringResource(R.string.dock_detail_player_pad_battery, player, name, percent)
}

@Composable
private fun StatusDetail(
    row: DockStatusRow,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
) {
    val lines =
        row.players.map { it.line() }.ifEmpty { listOf(row.detailText ?: stringResource(row.detail)) }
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
