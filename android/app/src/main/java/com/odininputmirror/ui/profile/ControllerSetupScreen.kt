package com.odininputmirror.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.ui.RowAction
import com.odininputmirror.ui.theme.dockColors

/** Everything the setup screen can ask for. */
class ControllerSetupActions(
    val onMapAll: () -> Unit,
    val onCancelMapping: () -> Unit,
    val onPickRow: (GamepadRole) -> Unit,
    val onPick: (RoleTarget) -> Unit,
    val onCancelPick: () -> Unit,
    val onClearRemap: (GamepadRole) -> Unit,
    val onPreset: (Remaps) -> Unit,
    val onResetToDefault: () -> Unit,
    val onClose: () -> Unit,
    /** Map one control by pressing it. */
    val onMapOne: (GamepadRole) -> Unit = {},
    /** Draw the pad the other way; only the drawing changes. */
    val onLayout: (PadLayout) -> Unit = {},
)

/** What the screen is doing; one at a time. */
internal enum class SetupMode { BROWSE, PICKING, PRESETS, MAPPING, SUMMARY }

/** What a finished Map All set and skipped, kept after the wizard closes so the screen can say so. */
internal data class MapSummary(
    val set: Set<GamepadRole>,
    val skipped: Int,
)

/**
 * One place for everything about the external controller: the pad drawn as an outline with a tile
 * for every control, lit as the console receives each press. A on a tile changes what it acts as, Y
 * resets it; Presets and Map All run on the same drawing, so the user never loses sight of the pad.
 */
@Composable
fun ControllerSetupScreen(
    test: TestUiState,
    wizard: WizardUiState,
    remap: RemapUiState,
    profileStatus: String?,
    actions: ControllerSetupActions,
    layout: PadLayout = PadLayout.OFFSET,
) {
    var selected by remember { mutableStateOf<SlotIcon?>(null) }
    var presets by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<MapSummary?>(null) }
    val focus = remember { FocusAnchor() }

    LaunchedEffect(wizard.saved) {
        if (wizard.saved && !wizard.single) {
            val fresh = wizard.wizard.fresh
            summary = MapSummary(fresh, wizard.steps.count { it.role !in fresh })
        }
    }

    val mode =
        when {
            wizard.open -> SetupMode.MAPPING
            summary != null -> SetupMode.SUMMARY
            presets -> SetupMode.PRESETS
            remap.picking != null -> SetupMode.PICKING
            else -> SetupMode.BROWSE
        }
    BackHandler {
        when (mode) {
            SetupMode.MAPPING -> actions.onCancelMapping()
            SetupMode.SUMMARY -> summary = null
            SetupMode.PRESETS -> presets = false
            SetupMode.PICKING -> actions.onCancelPick()
            // Nothing: while the pad is live its own B arrives here as Back, and trying B must not
            // close the screen. Close is one press up.
            SetupMode.BROWSE -> Unit
        }
    }
    AnchorFocus(focus, mode to test.slots.size, enabled = test.slots.isNotEmpty() || mode == SetupMode.MAPPING)

    var preview by remember { mutableStateOf<Remaps?>(null) }
    LaunchedEffect(mode) { if (mode != SetupMode.PRESETS) preview = null }
    val shown = preview ?: remap.remaps

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 28.dp, vertical = 18.dp),
        ) {
            when (mode) {
                SetupMode.MAPPING -> MappingHeader(wizard, focus, actions)
                SetupMode.SUMMARY ->
                    SummaryHeader(
                        summary = summary ?: MapSummary(emptySet(), 0),
                        focus = focus,
                        onAgain = {
                            summary = null
                            actions.onMapAll()
                        },
                        onDone = { summary = null },
                    )
                SetupMode.PRESETS ->
                    Header(
                        title = stringResource(R.string.controller_setup_presets),
                        subtitle = null,
                    ) { RowAction(stringResource(R.string.controller_setup_close), { presets = false }) }
                else -> {
                    // Off while the change sheet is open, so its focus cannot wander up to them.
                    val enabled = mode == SetupMode.BROWSE
                    Header(test.controllerName, profileStatus) {
                        RowAction(
                            stringResource(R.string.controller_setup_stick_on_top),
                            { actions.onLayout(PadLayout.OFFSET) },
                            enabled = enabled,
                            selected = layout == PadLayout.OFFSET,
                        )
                        RowAction(
                            stringResource(R.string.controller_setup_dpad_on_top),
                            { actions.onLayout(PadLayout.SYMMETRIC) },
                            enabled = enabled,
                            selected = layout == PadLayout.SYMMETRIC,
                        )
                        Spacer(Modifier.width(12.dp))
                        RowAction(
                            stringResource(R.string.controller_setup_presets),
                            { presets = true },
                            enabled = enabled,
                        )
                        RowAction(
                            stringResource(R.string.controller_setup_map_all),
                            actions.onMapAll,
                            enabled = enabled,
                        )
                        RowAction(stringResource(R.string.controller_setup_close), actions.onClose, enabled = enabled)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (test.slots.isEmpty()) {
                    Text(
                        test.blocker?.label() ?: stringResource(R.string.controller_setup_reading_the_controller),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                    )
                } else {
                    CalloutPad(
                        tiles = setupTiles(test, wizard, mode, shown, summary),
                        art = setupArt(test, wizard, mode),
                        modifier = Modifier.fillMaxSize(),
                        layout = layout,
                        focusable = mode == SetupMode.BROWSE,
                        anchor = if (mode == SetupMode.BROWSE) focus else null,
                        anchorIcon = selected,
                        onFocus = { selected = it },
                        onOpen = { icon ->
                            val role = test.slots.firstOrNull { it.icon == icon }?.role
                            if (role != null && role in remap.rows) actions.onPickRow(role)
                        },
                        onReset = { icon ->
                            test.slots
                                .firstOrNull { it.icon == icon }
                                ?.role
                                ?.let(actions.onClearRemap)
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            when (mode) {
                SetupMode.MAPPING -> MappingFooter(wizard)
                SetupMode.PRESETS ->
                    PresetCards(
                        current = remap.remaps,
                        focus = focus,
                        onPreview = { preview = it },
                        onApply = { remaps ->
                            actions.onPreset(remaps)
                            presets = false
                        },
                        onFactoryDefault = {
                            actions.onResetToDefault()
                            presets = false
                        },
                        onKeep = { presets = false },
                    )
                else ->
                    BrowseFooter(
                        test.blocker?.label() ?: remap.blocker?.label() ?: test.message
                            ?: stringResource(R.string.controller_setup_press_anything),
                    )
            }
        }
        val picking = remap.picking
        if (mode == SetupMode.PICKING && picking != null) {
            ChangeSheet(
                role = picking,
                remap = remap,
                focus = focus,
                onPick = actions.onPick,
                onMapByPressing = {
                    actions.onCancelPick()
                    actions.onMapOne(picking)
                },
            )
        }
    }
}

/** The tiles beside the drawing, for whichever mode the screen is in. */
@Composable
private fun setupTiles(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
    remaps: Remaps,
    summary: MapSummary?,
): List<CalloutTile> {
    val litTiles = test.lit.map(::tileFor).toSet()
    val step = wizard.current
    val target = if (step != null && !wizard.settling) tileFor(step.icon) else null
    val fresh = if (mode == SetupMode.MAPPING) wizard.wizard.fresh else summary?.set.orEmpty()
    return test.slots
        .filter { it.icon in LEFT_TILES || it.icon in RIGHT_TILES }
        .distinctBy { it.icon }
        .map { slot ->
            val acts = remaps.targetOf(slot.role)
            // Map All teaches which physical control is which; what each acts as is beside the point.
            val remapped = acts != RoleTarget(slot.role) && mode != SetupMode.MAPPING
            val look =
                when (mode) {
                    SetupMode.MAPPING ->
                        when {
                            slot.icon == target -> TileLook.TARGET
                            slot.role in fresh -> TileLook.DONE
                            else -> TileLook.DIM
                        }
                    SetupMode.SUMMARY -> if (slot.role in fresh) TileLook.DONE else TileLook.IDLE
                    else -> if (slot.icon in litTiles) TileLook.LIT else TileLook.IDLE
                }
            CalloutTile(
                icon = slot.icon,
                badge = badgeFor(slot.icon),
                text =
                    if (remapped) {
                        stringResource(R.string.controller_setup_acts_as, choiceName(acts))
                    } else {
                        roleName(slot.role)
                    },
                remapped = remapped,
                look = look,
            )
        }
}

private fun setupArt(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
): PadArt =
    if (mode == SetupMode.MAPPING) {
        PadArt(target = wizard.current?.takeIf { !wizard.settling }?.icon, dim = true)
    } else {
        PadArt(lit = test.lit)
    }

@Composable
private fun Header(
    title: String,
    subtitle: String?,
    titleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    buttons: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = titleColor,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(subtitle, color = MaterialTheme.dockColors.textMuted, fontSize = 13.sp, maxLines = 2)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
    }
}

/** Map All in progress: what to press, how far along, and no buttons the captured pad could never reach. */
@Composable
private fun MappingHeader(
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
) {
    val blocker = wizard.blocker
    val step = wizard.current
    val title =
        when {
            blocker != null -> blocker.label()
            step == null -> stringResource(R.string.controller_setup_saving)
            wizard.settling && wizard.settlingSkip -> stringResource(R.string.controller_setup_skipped_let_go)
            wizard.settling -> stringResource(R.string.controller_setup_got_it_let_go)
            else -> stepTitle(step.role)
        }
    Header(
        title = title,
        subtitle = null,
        titleColor = if (wizard.settling) MaterialTheme.dockColors.custom else MaterialTheme.colorScheme.onSurface,
    ) {
        if (blocker != null) {
            RowAction(
                stringResource(R.string.controller_setup_close),
                actions.onCancelMapping,
                Modifier.anchoredBy(focus),
            )
        } else if (wizard.single) {
            RowAction(stringResource(R.string.settings_cancel), actions.onCancelMapping, Modifier.anchoredBy(focus))
        }
    }
    if (blocker != null || step == null) return
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!wizard.single) {
            Text(
                stringResource(R.string.controller_setup_step_of, wizard.wizard.index + 1, wizard.steps.size),
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.width(10.dp))
            // A plain bar: Material's version draws a stop dot at the far end that read as a second marker.
            val progress = (wizard.wizard.index.toFloat() / wizard.steps.size.coerceAtLeast(1)).coerceIn(0f, 1f)
            Box(
                Modifier
                    .width(180.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.dockColors.highlight))
            }
            Spacer(Modifier.width(14.dp))
        }
        if (!wizard.settling) {
            Text(
                when {
                    step.role in wizard.wizard.captured && !wizard.single ->
                        stringResource(R.string.controller_setup_set_next_in_s, wizard.secondsLeft)
                    wizard.single -> stringResource(R.string.controller_setup_stops_in_s, wizard.secondsLeft)
                    else -> stringResource(R.string.controller_setup_skips_in_s, wizard.secondsLeft)
                },
                color = MaterialTheme.dockColors.textMuted,
                fontSize = 13.sp,
            )
        }
    }
    wizard.wizard.notice?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, maxLines = 2)
    }
}

@Composable
private fun stepTitle(role: GamepadRole): String =
    when (role) {
        GamepadRole.LEFTX -> stringResource(R.string.controller_setup_push_left_stick_right)
        GamepadRole.LEFTY -> stringResource(R.string.controller_setup_push_left_stick_down)
        GamepadRole.RIGHTX -> stringResource(R.string.controller_setup_push_right_stick_right)
        GamepadRole.RIGHTY -> stringResource(R.string.controller_setup_push_right_stick_down)
        else -> stringResource(R.string.controller_setup_press_on_controller, roleName(role))
    }

@Composable
private fun MappingFooter(wizard: WizardUiState) {
    if (wizard.blocker != null || wizard.single) return
    // No buttons: while mapping, every press on the controller is an answer, so it could never reach
    // one. The controller drives it, and it saves on its own at the end.
    Row(verticalAlignment = Alignment.CenterVertically) {
        FooterText(stringResource(R.string.controller_setup_to_skip_press_a_button), Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        FooterText(stringResource(R.string.controller_setup_back_cancels))
    }
}

@Composable
private fun SummaryHeader(
    summary: MapSummary,
    focus: FocusAnchor,
    onAgain: () -> Unit,
    onDone: () -> Unit,
) {
    Header(
        title = stringResource(R.string.controller_setup_saved),
        subtitle =
            if (summary.set.isEmpty()) {
                stringResource(R.string.mirror_nothing_was_pressed_so_nothing)
            } else {
                stringResource(R.string.controller_setup_saved_summary, summary.set.size, summary.skipped)
            },
    ) {
        RowAction(stringResource(R.string.controller_setup_map_all_again), onAgain)
        RowAction(stringResource(R.string.controller_setup_done), onDone, Modifier.anchoredBy(focus))
    }
}

@Composable
private fun BrowseFooter(message: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FooterText(message, Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        ButtonHint("A", stringResource(R.string.controller_setup_hint_change))
        Spacer(Modifier.width(14.dp))
        ButtonHint("Y", stringResource(R.string.controller_setup_hint_reset))
    }
}

@Composable
private fun FooterText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier = modifier,
        color = MaterialTheme.dockColors.textMuted,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
        maxLines = 2,
    )
}

@Composable
private fun ButtonHint(
    button: String,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(button, color = MaterialTheme.colorScheme.onSurface, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp)
    }
}
