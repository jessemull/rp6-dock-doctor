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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import com.odininputmirror.R
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.FaceSide
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.stickDirections
import com.odininputmirror.ui.RenameDialog
import com.odininputmirror.ui.RenameTarget
import com.odininputmirror.ui.RenameTargetSaver
import com.odininputmirror.ui.RowAction
import com.odininputmirror.ui.SetupPadChoice
import com.odininputmirror.ui.TestIds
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
    /** Whether the screen is showing, so Press to Map and Test never listen off screen. */
    val onShown: (Boolean) -> Unit = {},
    /** Call a controller by the name typed; empty goes back to its own. */
    val onRename: (RenameTarget, String) -> Unit = { _, _ -> },
)

/** What the screen is doing; one at a time. */
internal enum class SetupMode { BROWSE, TEST, PICKING, STICK, PRESETS, MAPPING }

/** The panel behind: the preset menu is not one, so closing it leaves the focus on its select. */
private val SetupMode.panel: SetupMode get() = if (this == SetupMode.PRESETS) SetupMode.BROWSE else this

/**
 * One place for everything about the external controller: the pad drawn as an outline with a tile
 * for every control. Test lights the button that was pressed; the tile says what that press does. A on a tile changes what it acts as, Y
 * resets it; Presets and Press to Map run on the same drawing, so the user never loses sight of the pad.
 */
@Suppress("LongParameterList")
@Composable
fun ControllerSetupScreen(
    test: TestUiState,
    wizard: WizardUiState,
    remap: RemapUiState,
    actions: ControllerSetupActions,
    layout: PadLayout = PadLayout.OFFSET,
    /** Where each face button sits on the loaded pad, from the controller database. */
    faceSides: Map<GamepadRole, FaceSide> = emptyMap(),
    /** Screen names of the face buttons, and the profile role each one fills. */
    faceLink: FaceLink = FaceLink(faceSides),
    /** The pad is read through Android with no mirror running; the handheld's own controls navigate. */
    undocked: Boolean = false,
    pads: List<SetupPadChoice> = emptyList(),
    setupPlayer: Int = 1,
    /** The controller picked, ahead of [setupPlayer] while it is being read. */
    chosenPlayer: Int = setupPlayer,
    onSelectPad: (Int) -> Unit = {},
    /** The controller has been turned off or has gone to sleep. */
    disconnected: Boolean = false,
    /** The handheld has M1 and M2. */
    rearKeys: Boolean = false,
) {
    LandscapeWhileShown()
    var selected by remember { mutableStateOf<SlotIcon?>(null) }
    var choosingPreset by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var confirmingReset by remember { mutableStateOf(false) }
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
    SessionEffects(lost = testing && (test.blocker != null || disconnected), endTest, actions.session.onShown)
    val lostPad = lostPadLine(disconnected, wizard.listening, actions.mapping.onPause)
    ResumeTest(testing, setupPlayer, test, actions.session.onTesting)
    SilencePadWhileTesting(testing, undocked)
    // The controls behind the Reset question take no focus while it is up.
    val browsing =
        setupMode(wizard.open, testing, choosingPreset, remap.picking != null, stick != null) ==
            SetupMode.BROWSE &&
            !confirmingReset

    val mode = setupMode(wizard.open, testing, choosingPreset, remap.picking != null, stick != null)
    val moving = mode != SetupMode.TEST && !(mode == SetupMode.MAPPING && wizard.listening)
    // Asked again for another pad or once its controls are read, and off while the app is not showing.
    LifecycleStartEffect(moving, setupPlayer, test.slots.isNotEmpty()) {
        actions.session.onNavigable(moving)
        onStopOrDispose { actions.session.onNavigable(false) }
    }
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
            // B arrives here as Back. Browsing it only dismisses the Reset question; leaving is the
            // footer's Close.
            SetupMode.BROWSE -> confirmingReset = false
        }
    }
    // Navigating Press to Map, the capture is closed and the controller can move between tiles to redo one.
    val navigable = wizard.paused && !wizard.confirming
    AnchorFocus(
        focus,
        // A disconnect greys out the button that may have had focus.
        listOf(mode.panel, test.slots.size, wizard.paused, wizard.confirming, confirmingReset, disconnected),
        enabled = test.slots.isNotEmpty() || mode == SetupMode.MAPPING || confirmingReset,
    )

    val screenSlots = remember(test.slots, faceLink) { test.slots.map { it.namedOnScreen(faceLink) } }
    val screenRemap = remember(remap, faceLink) { remap.namedOnScreen(faceLink) }
    val shown = faceLink.screenRemaps(remap.remaps)
    val presetField = remember { FocusRequester() }
    val layoutField = remember { FocusRequester() }
    val doneButton = remember { FocusRequester() }
    val rearFocus = remember { RearFocus() }
    // The name the picker gives the pad, which tells two of the same model apart.
    val name = pads.shownName(chosenPlayer, test.controllerName)
    // Test and Press to Map need the controls read, and forwarding; remaps and presets still save
    // without it.
    val live = canTest(test, disconnected)

    // Setup covers the wizard, which must not take a tap on this screen's blank areas.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).blocksTouches()) {
        Column(
            Modifier
                .fillMaxSize()
                // Not the system bars: they are hidden here, and making room for them until they go would
                // lay everything out squeezed and then jump.
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 28.dp, vertical = 12.dp),
        ) {
            // Title on the left; the actions for this mode sit opposite, split between the top and bottom.
            // As tall in every mode, so the drawing below never shifts between them.
            Column(Modifier.heightIn(min = HEADER_HEIGHT * LocalDensity.current.fontScale.coerceAtLeast(1f))) {
                when (mode) {
                    SetupMode.MAPPING -> MappingHeader(wizard, focus, actions.mapping, lostPad)
                    SetupMode.TEST ->
                        Header(
                            title = name,
                            subtitle =
                                lostPad ?: test.blocker?.label()
                                    ?: stringResource(R.string.controller_setup_press_anything),
                            // Touch only: every button on the controller is being tested.
                            titleContent =
                                padPicker(
                                    name,
                                    pads,
                                    setupPlayer,
                                    onSelectPad,
                                    enabled = true,
                                    focusable = false,
                                ),
                        )
                    else ->
                        Header(
                            title = name,
                            subtitle =
                                lostPad ?: test.blocker?.label() ?: remap.blocker?.label() ?: test.message
                                    ?: stringResource(R.string.controller_setup_browse_hint),
                            reading = test.slots.isEmpty() && test.blocker == null,
                            titleContent = padPicker(name, pads, chosenPlayer, onSelectPad, enabled = !confirmingReset),
                        ) {
                            BrowseActions(
                                enabled = browsing,
                                live = live,
                                onTest = startTest,
                                onMapAll = actions.onMapAll,
                            )
                        }
                }
            }
            val tiles =
                setupTiles(test.copy(slots = screenSlots), wizard, mode, shown, rearKeys)
            // The rear tiles, for what is under the drawing to send focus up to, while they are listed.
            val rearShown = rearFocus.takeIf { tiles.any { it.icon in BOTTOM_TILES } }
            Spacer(Modifier.height(8.dp))
            // Nudged up: centred between the header and the footer, the drawing reads as sitting low.
            Box(
                Modifier.fillMaxWidth().weight(1f).offset(y = PAD_LIFT + rearLift(rearKeys)),
                contentAlignment = Alignment.Center,
            ) {
                val blocker = test.blocker
                if (test.slots.isEmpty() && blocker != null) {
                    Text(blocker.label(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                } else {
                    // Same wait as Press to Map: the tiles, lines, and drawing are all there, dimmed. One
                    // pad for both, as a second one would start over and flash when the controls arrive.
                    val reading = test.slots.isEmpty()
                    CalloutPad(
                        tiles = tiles,
                        rear = rearFocus.takeIf { rearKeys },
                        art = setupArt(test, wizard, mode, faceSides),
                        modifier = Modifier.fillMaxSize(),
                        layout = layout,
                        focusable = !reading && (browsing || (mode == SetupMode.MAPPING && navigable)),
                        anchor = if (browsing && !reading) focus else null,
                        anchorIcon = selected,
                        below = if (mode == SetupMode.MAPPING) doneButton else layoutField,
                        player = chosenPlayer,
                        onTile =
                            TileActions(
                                onFocus = { selected = it },
                                onOpen = { icon ->
                                    val role = screenSlots.firstOrNull { it.icon == icon }?.role
                                    when {
                                        role == null -> Unit
                                        mode == SetupMode.MAPPING -> actions.mapping.onRedo(role)
                                        stickDirections(role).isNotEmpty() -> {
                                            selected = icon
                                            stick = role
                                        }
                                        role in screenRemap.rows -> actions.onPickRow(faceLink.profileRole(role))
                                    }
                                },
                                onReset = { icon ->
                                    if (mode != SetupMode.BROWSE) return@TileActions
                                    screenSlots
                                        .firstOrNull { it.icon == icon }
                                        ?.role
                                        ?.let { actions.onClearRemap(faceLink.profileRole(it)) }
                                },
                            ),
                        stickMenu =
                            stick
                                ?.takeIf { remap.picking == null }
                                ?.let { press ->
                                    screenSlots.firstOrNull { it.role == press }?.icon?.let { icon ->
                                        OpenStickMenu(icon) {
                                            StickMenu(
                                                press = press,
                                                remap = screenRemap,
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
                    SetupMode.MAPPING ->
                        Box(Modifier.upTo(rearShown?.m1)) {
                            MappingFooter(wizard, focus, actions, doneButton)
                        }
                    SetupMode.TEST ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TestHold(test.exitHold)
                            Spacer(Modifier.weight(1f))
                            // Touch only: the controller is being tested, so nothing takes focus.
                            RowAction(
                                stringResource(R.string.controller_setup_done),
                                endTest,
                                Modifier.focusProperties { canFocus = false },
                            )
                        }
                    else ->
                        BrowseFooter(
                            // Off while the change sheet or preset list is open, so focus cannot wander to them.
                            enabled = browsing,
                            // Nothing is known about the pad until it has been read.
                            resettable = test.hasBeenRead,
                            rename = pads.firstOrNull { it.player == chosenPlayer }?.rename,
                            onRename = actions.session.onRename,
                            onReset = { confirmingReset = true },
                            onClose = actions.onClose,
                            upLeft = rearShown?.m2,
                            upRight = rearShown?.m1,
                        ) {
                            LayoutSelect(layout, browsing, actions.session.onLayout, layoutField)
                            Spacer(Modifier.width(8.dp))
                            PresetSelect(
                                current = remap.remaps,
                                open = mode == SetupMode.PRESETS,
                                focusable = (browsing || mode == SetupMode.PRESETS) && remap.rows.isNotEmpty(),
                                requester = presetField,
                                actions =
                                    PresetActions(
                                        onOpen = { choosingPreset = true },
                                        onApply = { remaps ->
                                            actions.onPreset(remaps)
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
            remap = screenRemap,
            faceLink = faceLink,
            wizard = wizard,
            focus = focus,
            actions = actions,
            confirmingReset = confirmingReset,
            onCancelReset = { confirmingReset = false },
            onConfirmReset = {
                confirmingReset = false
                actions.onResetToDefault()
            },
        )
    }
}

/** Test and Press to Map need the controller there, its controls read, and forwarding. */
private fun canTest(
    test: TestUiState,
    disconnected: Boolean,
): Boolean = !disconnected && test.slots.isNotEmpty() && test.blocker != MappingBlocker.TestNeedsForwarding

/** Whatever covers the screen in this mode: a choice list, or Press to Map's question. */
@Composable
private fun Sheets(
    mode: SetupMode,
    remap: RemapUiState,
    faceLink: FaceLink,
    wizard: WizardUiState,
    focus: FocusAnchor,
    actions: ControllerSetupActions,
    confirmingReset: Boolean,
    onCancelReset: () -> Unit,
    onConfirmReset: () -> Unit,
) {
    val picking = remap.picking
    when {
        mode == SetupMode.PICKING && picking != null ->
            ChangeSheet(
                from = picking,
                remap = remap,
                focus = focus,
                onPick = { actions.onPick(faceLink.profileOf(it)) },
                onCancel = actions.onCancelPick,
            )
        mode == SetupMode.MAPPING && wizard.confirming -> ConfirmWindow(wizard, focus, actions)
        confirmingReset ->
            ResetConfirmWindow(focus = focus, onCancel = onCancelReset, onReset = onConfirmReset)
    }
}

/** The tiles beside the drawing, for whichever mode the screen is in. */
@Composable
private fun setupTiles(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
    remaps: Remaps,
    /** The handheld has M1 and M2. */
    rearKeys: Boolean,
): List<CalloutTile> {
    if (test.slots.isEmpty()) return loadingTiles(remaps, rear = rearKeys)
    val litTiles = test.lit.map(::tileFor).toSet()
    val step = wizard.current
    val listening = wizard.listening
    // A stick's tilt has no tile of its own; the drawing shows which way, and its click tile waits.
    val target = if (step != null && listening) tileFor(step.icon) else null
    return test.slots
        .filter { it.icon in LEFT_TILES || it.icon in RIGHT_TILES || it.icon in BOTTOM_TILES }
        .distinctBy { it.icon }
        .map { slot ->
            val acts = remaps.targetOf(slot.role)
            // Changing what controls do, a stick's tile stands for the whole stick: its press and each way.
            val ways = stickDirections(slot.role)
            val wholeStick = ways.isNotEmpty()
            val remapped = remaps.changes(slot.role)
            // Press to Map dims a control until this walk sets it. A saved mapping stays on the tile, dimmed.
            val setNow = mappingSet(slot.role, ways, wizard.wizard.fresh)
            val look =
                when (mode) {
                    SetupMode.MAPPING ->
                        when {
                            slot.icon == target -> TileLook.TARGET
                            setNow -> TileLook.IDLE
                            else -> TileLook.DIM
                        }
                    SetupMode.TEST -> if (slot.icon in litTiles) TileLook.LIT else TileLook.IDLE
                    else -> TileLook.IDLE
                }
            val mapping = mode == SetupMode.MAPPING
            val stickStep =
                step?.takeIf {
                    mapping && wholeStick && tileFor(it.icon) == slot.icon
                }
            // Once this walk sets a control, the long label is the button that was pressed.
            val pressed = wizard.wizard.pressed[slot.role]?.takeIf { mapping && setNow && !wholeStick }
            val shownText =
                when {
                    stickStep != null -> choiceName(RoleTarget(stickStep.role, stickStep.direction))
                    wholeStick -> stickName(slot.role)
                    pressed != null -> pressedName(pressed, test.meaning)
                    remapped -> choiceName(acts)
                    else -> roleName(slot.role)
                }
            CalloutTile(
                icon = slot.icon,
                badge = badgeFor(slot.icon),
                text = shownText,
                // Green marks a remap, under an open menu or list too. Test lights the button that was
                // pressed, and Press to Map uses green for this walk.
                remapped = remapped && mode != SetupMode.TEST && mode != SetupMode.MAPPING,
                look = look,
                stick = wholeStick,
                set = mapping && setNow,
                spoken =
                    when {
                        stickStep != null -> shownText
                        pressed != null && shownText == roleName(slot.role) -> shownText
                        pressed != null ->
                            stringResource(R.string.controller_setup_spoken_pressed, roleName(slot.role), shownText)
                        else -> spokenControl(slot.role, remaps)
                    },
            )
        }
}

/** A stick is set once its click and both axes are in the mapping; any other control once its role is. */
private fun mappingSet(
    role: GamepadRole,
    ways: List<RoleTarget>,
    filled: Collection<GamepadRole>,
): Boolean =
    if (ways.isEmpty()) {
        role in filled
    } else {
        role in filled && ways.all { it.role in filled }
    }

private fun setupArt(
    test: TestUiState,
    wizard: WizardUiState,
    mode: SetupMode,
    faceSides: Map<GamepadRole, FaceSide>,
): PadArt =
    if (test.slots.isEmpty()) {
        PadArt(dim = true, faceSides = faceSides)
    } else if (mode == SetupMode.MAPPING) {
        PadArt(
            target = wizard.current?.takeIf { wizard.listening }?.icon,
            dim = true,
            faceSides = faceSides,
        )
    } else {
        PadArt(lit = if (mode == SetupMode.TEST) test.lit else emptySet(), faceSides = faceSides)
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
    modifier: Modifier = Modifier,
    titleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    /** The controller is still being read: a spinner stands in for the subtitle. */
    reading: Boolean = false,
    titleContent: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (titleContent != null) {
                titleContent()
            } else {
                Text(
                    title,
                    color = titleColor,
                    fontSize = 19.sp,
                    lineHeight = TITLE_LINE,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (reading) {
                Reading(Modifier.padding(top = 2.dp))
            } else if (subtitle != null) {
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.dockColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = SUBTITLE_LINE,
                    maxLines = 2,
                )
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

/** Test and Press to Map, in the browse header. */
@Composable
private fun BrowseActions(
    enabled: Boolean,
    /** The controls are read and forwarding: Test and Press to Map need both. */
    live: Boolean,
    onTest: () -> Unit,
    onMapAll: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RowAction(
            stringResource(R.string.controller_setup_test),
            onTest,
            enabled = enabled && live,
            leading = { Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = it) },
            modifier = Modifier.testTag(TestIds.SETUP_TEST),
        )
        RowAction(
            stringResource(R.string.controller_setup_map_all),
            onMapAll,
            enabled = enabled && live,
            leading = { Icon(Icons.Filled.PanToolAlt, null, Modifier.size(18.dp), tint = it) },
            modifier = Modifier.testTag(TestIds.SETUP_MAP_ALL),
        )
    }
}

internal const val RESET_FOOTER_TAG = "reset:footer"

/** The drawing and preset selects on the left; Rename, Reset and Close on the right. */
@Composable
private fun BrowseFooter(
    enabled: Boolean,
    resettable: Boolean,
    /** The controller on screen; null while there is none to rename. */
    rename: RenameTarget?,
    onRename: (RenameTarget, String) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    /** Where up goes from the selects and from the buttons; null leaves it to the screen. */
    upLeft: FocusRequester?,
    upRight: FocusRequester?,
    selects: @Composable () -> Unit,
) {
    var renaming by rememberSaveable(stateSaver = RenameTargetSaver) { mutableStateOf<RenameTarget?>(null) }
    renaming?.let { target ->
        RenameDialog(target, onRename = { onRename(target, it) }, onDismiss = { renaming = null })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.upTo(upLeft), verticalAlignment = Alignment.CenterVertically) { selects() }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(16.dp))
        RowAction(
            stringResource(R.string.controller_rename),
            { renaming = rename },
            Modifier.upTo(upRight).testTag(TestIds.SETUP_RENAME),
            enabled = enabled && rename != null,
        )
        Spacer(Modifier.width(8.dp))
        RowAction(
            stringResource(R.string.controller_setup_reset),
            onReset,
            Modifier.upTo(upRight).testTag(RESET_FOOTER_TAG),
            enabled = enabled && resettable,
        )
        Spacer(Modifier.width(8.dp))
        RowAction(
            stringResource(R.string.controller_setup_close),
            onClose,
            Modifier.upTo(upRight).testTag(TestIds.SETUP_CLOSE),
            enabled = enabled,
        )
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

// Room for a title and two lines under it, so a longer line never moves the drawing.
private val HEADER_HEIGHT = 58.dp
