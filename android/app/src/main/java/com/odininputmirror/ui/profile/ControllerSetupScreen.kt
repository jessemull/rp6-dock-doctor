package com.odininputmirror.ui.profile

import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PanToolAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections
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
    /** Open the choice list for one part of a stick: its press or one way it is pushed. */
    val onPickPart: (RoleTarget) -> Unit = {},
    val session: SessionActions = SessionActions(),
    val mapping: MappingActions = MappingActions(),
)

/** How the screen itself is used: the drawing, testing, and whether the controller can move around it. */
class SessionActions(
    /** Draw the pad the other way; only the drawing changes. */
    val onLayout: (PadLayout) -> Unit = {},
    /** Start (true) or stop lighting presses; nothing on screen takes the controller's input meanwhile. */
    val onTesting: (Boolean) -> Unit = {},
    /** Whether the controller can move around the screen now: not testing, no capture step listening. */
    val onNavigable: (Boolean) -> Unit = {},
)

/** What the screen is doing; one at a time. */
internal enum class SetupMode { BROWSE, TEST, PICKING, STICK, PRESETS, MAPPING }

/**
 * One place for everything about the external controller: the pad drawn as an outline with a tile
 * for every control, lit as the console receives each press. A on a tile changes what it acts as, Y
 * resets it; Presets and Press to Map run on the same drawing, so the user never loses sight of the pad.
 */
@Composable
fun ControllerSetupScreen(
    test: TestUiState,
    wizard: WizardUiState,
    remap: RemapUiState,
    // Something the user should know about this pad's setup, shown when nothing more pressing is.
    warning: String?,
    actions: ControllerSetupActions,
    layout: PadLayout = PadLayout.OFFSET,
    /** The pad is read through Android with no mirror running; the handheld's own controls navigate. */
    undocked: Boolean = false,
) {
    LandscapeWhileShown()
    var selected by remember { mutableStateOf<SlotIcon?>(null) }
    var choosingPreset by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    // The stick whose parts menu is open, by its press. The choice window covers it; Done or Cancel
    // brings the menu back so each part can be set without reopening the stick.
    var stick by remember { mutableStateOf<GamepadRole?>(null) }
    val focus = remember { FocusAnchor() }
    val startTest = {
        testing = true
        actions.session.onTesting(true)
    }
    val endTest = {
        testing = false
        actions.session.onTesting(false)
    }
    LaunchedEffect(test.exitRequested) { if (testing && test.exitRequested) endTest() }

    val mode =
        when {
            wizard.open -> SetupMode.MAPPING
            testing -> SetupMode.TEST
            choosingPreset -> SetupMode.PRESETS
            remap.picking != null -> SetupMode.PICKING
            stick != null -> SetupMode.STICK
            else -> SetupMode.BROWSE
        }
    val moving = mode != SetupMode.TEST && !(mode == SetupMode.MAPPING && wizard.listening)
    LaunchedEffect(moving) { actions.session.onNavigable(moving) }
    DisposableEffect(Unit) { onDispose { actions.session.onNavigable(false) } }
    BackHandler {
        when (mode) {
            // B while navigating goes back to mapping, and Back while mapping goes to navigating. In the
            // confirmation window it is Keep Going, so a stray B never throws the whole mapping away.
            SetupMode.MAPPING ->
                when {
                    wizard.blocker != null -> actions.onCancelMapping()
                    wizard.confirming -> actions.mapping.onKeepGoing()
                    wizard.paused -> actions.mapping.onResume()
                    else -> actions.mapping.onPause()
                }
            SetupMode.PRESETS -> choosingPreset = false
            SetupMode.PICKING -> actions.onCancelPick()
            SetupMode.STICK -> stick = null
            // Undocked, Back is the handheld's own B, never the pad being tried.
            SetupMode.TEST -> if (undocked) endTest()
            // Nothing: B arrives here as Back. Testing, B is only being tried; browsing, Close is one
            // press up.
            SetupMode.BROWSE -> Unit
        }
    }
    // Navigating Press to Map, the capture is closed and the controller can move between tiles to redo one.
    val navigable = wizard.paused && !wizard.confirming
    AnchorFocus(
        focus,
        Triple(mode, test.slots.size, wizard.paused to wizard.confirming),
        enabled =
            test.slots.isNotEmpty() || mode == SetupMode.MAPPING,
    )

    var preview by remember { mutableStateOf<Remaps?>(null) }
    LaunchedEffect(mode) { if (mode != SetupMode.PRESETS) preview = null }
    val shown = preview ?: remap.remaps
    val presetField = remember { FocusRequester() }
    val layoutField = remember { FocusRequester() }
    // Without forwarding nothing lights and Press to Map cannot capture; remaps and presets still save.
    val live = test.blocker != MappingBlocker.TestNeedsForwarding

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                // Not the system bars: they are hidden here, and making room for them until they go would
                // lay everything out squeezed and then jump.
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 28.dp, vertical = 12.dp),
        ) {
            // What is on screen and the way out up top; what can be pressed along the bottom.
            when (mode) {
                SetupMode.MAPPING -> MappingHeader(wizard, focus, actions)
                SetupMode.TEST ->
                    Header(
                        title = test.controllerName,
                        subtitle = test.blocker?.label() ?: stringResource(R.string.controller_setup_press_anything),
                    ) {
                        // Touch only: the controller is being tested, so nothing takes focus.
                        RowAction(
                            stringResource(R.string.controller_setup_done),
                            endTest,
                            Modifier.focusProperties { canFocus = false },
                        )
                    }
                else ->
                    Header(
                        title = test.controllerName,
                        subtitle =
                            test.blocker?.label() ?: remap.blocker?.label() ?: test.message ?: warning
                                ?: stringResource(R.string.controller_setup_browse_hint),
                        reading = test.slots.isEmpty() && test.blocker == null,
                    ) {
                        RowAction(
                            stringResource(R.string.controller_setup_close),
                            actions.onClose,
                            enabled = mode == SetupMode.BROWSE,
                        )
                    }
            }
            Spacer(Modifier.height(8.dp))
            // Nudged up: centred between the header and the footer, the drawing reads as sitting low.
            Box(
                Modifier.fillMaxWidth().weight(1f).offset(y = PAD_LIFT),
                contentAlignment = Alignment.Center,
            ) {
                val blocker = test.blocker
                if (test.slots.isEmpty() && blocker != null) {
                    Text(blocker.label(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                } else if (test.slots.isEmpty()) {
                    // The drawing needs no reading, so it waits dimmed and the tiles join it once read.
                    CalloutPad(
                        tiles = emptyList(),
                        art = PadArt(dim = true),
                        modifier = Modifier.fillMaxSize(),
                        layout = layout,
                        focusable = false,
                    )
                } else {
                    CalloutPad(
                        tiles = setupTiles(test, wizard, mode, shown),
                        art = setupArt(test, wizard, mode),
                        modifier = Modifier.fillMaxSize(),
                        layout = layout,
                        focusable = mode == SetupMode.BROWSE || (mode == SetupMode.MAPPING && navigable),
                        anchor = if (mode == SetupMode.BROWSE) focus else null,
                        anchorIcon = selected,
                        below = layoutField,
                        onFocus = { selected = it },
                        onOpen = { icon ->
                            val role = test.slots.firstOrNull { it.icon == icon }?.role
                            when {
                                role == null -> Unit
                                mode == SetupMode.MAPPING -> actions.mapping.onRedo(role)
                                stickDirections(role).isNotEmpty() -> {
                                    selected = icon
                                    stick = role
                                }
                                role in remap.rows -> actions.onPickRow(role)
                            }
                        },
                        onReset = { icon ->
                            if (mode != SetupMode.BROWSE) return@CalloutPad
                            test.slots
                                .firstOrNull { it.icon == icon }
                                ?.role
                                ?.let(actions.onClearRemap)
                        },
                        stickMenu =
                            stick
                                ?.takeIf { remap.picking == null }
                                ?.let { press ->
                                    test.slots.firstOrNull { it.role == press }?.icon?.let { icon ->
                                        OpenStickMenu(icon) {
                                            StickMenu(
                                                press = press,
                                                remap = remap,
                                                onOpen = actions.onPickPart,
                                                onClose = { stick = null },
                                            )
                                        }
                                    }
                                },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            // At least a select's height whatever the mode, so the drawing above never shifts between them.
            Box(Modifier.fillMaxWidth().heightIn(min = 30.dp), contentAlignment = Alignment.CenterStart) {
                when (mode) {
                    SetupMode.MAPPING -> MappingFooter(wizard, focus, actions)
                    SetupMode.TEST ->
                        TestHold(test.exitHold)
                    else ->
                        BrowseFooter(
                            // Off while the change sheet or preset list is open, so focus cannot wander to them.
                            enabled = mode == SetupMode.BROWSE,
                            live = live,
                            onTest = startTest,
                            actions = actions,
                        ) {
                            LayoutSelect(layout, mode == SetupMode.BROWSE, actions.session.onLayout, layoutField)
                            Spacer(Modifier.width(8.dp))
                            PresetSelect(
                                current = remap.remaps,
                                open = mode == SetupMode.PRESETS,
                                focusable = mode == SetupMode.BROWSE && remap.rows.isNotEmpty(),
                                requester = presetField,
                                actions =
                                    PresetActions(
                                        onOpen = { choosingPreset = true },
                                        onPreview = { preview = it },
                                        onApply = { remaps ->
                                            actions.onPreset(remaps)
                                            choosingPreset = false
                                        },
                                        onFactoryDefault = {
                                            actions.onResetToDefault()
                                            choosingPreset = false
                                        },
                                        onClose = { choosingPreset = false },
                                    ),
                            )
                        }
                }
            }
        }
        Sheets(
            mode = mode,
            remap = remap,
            wizard = wizard,
            focus = focus,
            actions = actions,
        )
    }
}

/** Whatever covers the screen in this mode: a choice list, or Press to Map's question. */
@Composable
private fun Sheets(
    mode: SetupMode,
    remap: RemapUiState,
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
) {
    val picking = remap.picking
    when {
        mode == SetupMode.PICKING && picking != null ->
            ChangeSheet(
                from = picking,
                remap = remap,
                focus = focus,
                onPick = actions.onPick,
                onCancel = actions.onCancelPick,
            )
        mode == SetupMode.MAPPING && wizard.confirming -> ConfirmWindow(wizard, focus, actions)
    }
}

/** The tiles beside the drawing, for whichever mode the screen is in. */
@Composable
private fun setupTiles(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
    remaps: Remaps,
): List<CalloutTile> {
    val litTiles = test.lit.map(::tileFor).toSet()
    val step = wizard.current
    val listening = wizard.listening
    // A stick's tilt has no tile of its own; the drawing shows which way, and its click tile waits.
    val target = if (step != null && listening && !step.role.isStick) tileFor(step.icon) else null
    val fresh = if (mode == SetupMode.MAPPING) wizard.wizard.fresh else emptySet()
    return test.slots
        .filter { it.icon in LEFT_TILES || it.icon in RIGHT_TILES }
        .distinctBy { it.icon }
        .map { slot ->
            val acts = remaps.targetOf(slot.role)
            // Changing what controls do, a stick's tile stands for the whole stick: its press and each way.
            val ways = stickDirections(slot.role)
            val wholeStick = ways.isNotEmpty() && mode != SetupMode.MAPPING && mode != SetupMode.TEST
            // Press to Map teaches which physical control is which; what each acts as is beside the point.
            val remapped =
                mode != SetupMode.MAPPING &&
                    (acts != RoleTarget(slot.role) || (wholeStick && ways.any { remaps.targetOf(it) != it }))
            val look =
                when (mode) {
                    SetupMode.MAPPING ->
                        when {
                            slot.icon == target -> TileLook.TARGET
                            slot.role in wizard.wizard.captured -> TileLook.IDLE
                            else -> TileLook.DIM
                        }
                    SetupMode.TEST -> if (slot.icon in litTiles) TileLook.LIT else TileLook.IDLE
                    else -> TileLook.IDLE
                }
            val mapping = mode == SetupMode.MAPPING
            val pressed = wizard.wizard.pressed[slot.role]?.takeIf { mapping && slot.role in fresh }
            CalloutTile(
                icon = slot.icon,
                badge = badgeFor(slot.icon),
                pressed = pressed?.let { pressedLabel(it) },
                unset = mapping && slot.role !in wizard.wizard.captured,
                text =
                    when {
                        wholeStick -> stickName(slot.role)
                        remapped -> choiceName(acts)
                        else -> roleName(slot.role)
                    },
                remapped = remapped,
                look = look,
                stick = wholeStick,
            )
        }
}

private fun setupArt(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
): PadArt =
    if (mode == SetupMode.MAPPING) {
        PadArt(
            target = wizard.current?.takeIf { wizard.listening }?.icon,
            dim = true,
        )
    } else {
        PadArt(lit = if (mode == SetupMode.TEST) test.lit else emptySet())
    }

/**
 * Holds the screen in landscape, either way up, with the status and navigation bars hidden until swiped
 * in, and gives both back on leaving: the drawing with a column of labels each side needs more width than
 * a portrait screen has, and every bit of a handheld's height.
 */
@Composable
private fun LandscapeWhileShown() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val behaviorBefore = bars.systemBarsBehavior
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = behaviorBefore
            activity.requestedOrientation = before
        }
    }
}

@Composable
internal fun Header(
    title: String,
    subtitle: String?,
    titleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    /** The controller is still being read: a spinner stands in for the subtitle. */
    reading: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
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
            if (reading) {
                Reading(Modifier.padding(top = 2.dp))
            } else if (subtitle != null) {
                Text(subtitle, color = MaterialTheme.dockColors.textMuted, fontSize = 13.sp, maxLines = 2)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing()
        }
    }
}

/** Testing: how to stop, and how far through holding Select + Start to stop the user is. */
@Composable
private fun TestHold(hold: Float) {
    Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        FooterText(stringResource(R.string.controller_setup_hold_b_to_finish))
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .width(120.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.fillMaxWidth(hold).fillMaxHeight().background(MaterialTheme.dockColors.focus))
        }
    }
}

/** The drawing and preset selects on the left; Test and Press to Map on the right. */
@Composable
private fun BrowseFooter(
    enabled: Boolean,
    /** Forwarding: Test and Press to Map read through it, so they are off without it. */
    live: Boolean,
    onTest: () -> Unit,
    actions: ControllerSetupActions,
    selects: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        selects()
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RowAction(
                stringResource(R.string.controller_setup_test),
                onTest,
                enabled = enabled && live,
                leading = { Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = it) },
            )
            RowAction(
                stringResource(R.string.controller_setup_map_all),
                actions.onMapAll,
                enabled = enabled && live,
                leading = { Icon(Icons.Filled.PanToolAlt, null, Modifier.size(18.dp), tint = it) },
            )
        }
    }
}

@Composable
internal fun FooterText(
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

private val PAD_LIFT = (-8).dp
