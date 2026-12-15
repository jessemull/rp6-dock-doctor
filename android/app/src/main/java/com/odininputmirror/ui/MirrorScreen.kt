package com.odininputmirror.ui

import com.odininputmirror.ui.profile.ControllerSetupActions
import com.odininputmirror.ui.profile.ControllerSetupScreen
import com.odininputmirror.domain.profile.ProfileSource
import com.odininputmirror.domain.profile.describeProfileSource
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.odininputmirror.MainActivity
import com.odininputmirror.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal fun Context.findMainActivity(): MainActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is MainActivity) return current
        current = current.baseContext
    }
    return null
}

/**
 * The dock-mirror screen: which pads are in use, the automatic-mirror switch, and the pickers.
 *
 * DEVICE-CHECK (on handheld): with two pads connected, open the internal picker and choose a pad
 * that is not the known built-in, then Automatic; pin and unpin a favorite; leave Settings and
 * confirm the D-pad still moves without a face-button press. Dock and undock once and confirm the
 * mode line.
 * Checklist: .cursor/review/criteria/device.md (DEV-01 through DEV-09). Not covered by a JVM test.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MirrorScreen(viewModel: MirrorViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wizardState by viewModel.mappingWizard.state.collectAsStateWithLifecycle()
    val testState by viewModel.controllerTest.state.collectAsStateWithLifecycle()
    val remapState by viewModel.remapEditor.state.collectAsStateWithLifecycle()
    // Above the early returns: it has to survive the main screen leaving composition while Settings
    // is up, and so does the note to give the gear its focus back on the way out.
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var controllersOpen by rememberSaveable { mutableStateOf(false) }
    var wizardOpen by rememberSaveable { mutableStateOf(false) }
    var wizardPromptChecked by rememberSaveable { mutableStateOf(false) }
    var focusGearOnReturn by remember { mutableStateOf(false) }
    val settingsFocus = remember { FocusRequester() }
    val appContext = LocalContext.current.applicationContext

    fun markSetupDone() {
        val graph = com.odininputmirror.data.InputMirrorGraph.of(
            appContext,
            forceDockMode = com.odininputmirror.BuildConfig.FORCE_DOCK_MODE_FOR_DEV,
        )
        graph.settingsRepository.setSetupCompleted(true)
        wizardOpen = false
    }

    if (controllersOpen) {
        val controllersViewModel: ControllersViewModel =
            viewModel(factory = ControllersViewModel.factory(LocalContext.current))
        ControllersScreen(
            viewModel = controllersViewModel,
            onClose = { controllersOpen = false },
            onOpenSetup = {
                controllersOpen = false
                wizardOpen = true
            },
        )
        return
    }

    if (settingsOpen) {
        val settingsViewModel: SettingsViewModel =
            viewModel(factory = SettingsViewModel.factory(LocalContext.current))
        SettingsScreen(
            viewModel = settingsViewModel,
            onOpenControllers = {
                settingsOpen = false
                controllersOpen = true
            },
            onClose = {
                focusGearOnReturn = true
                settingsOpen = false
            },
        )
        return
    }

    if (wizardOpen) {
        SetupWizardScreen(
            onOpenControllers = { controllersOpen = true },
            onFinished = { markSetupDone() },
            onSkip = { markSetupDone() },
        )
        return
    }

    // A whole screen rather than an overlay: the pad, its mapping and its remaps are the only thing
    // happening while it is open, and the controller is answering it rather than driving the UI behind.
    if (testState.open) {
        // A saved mapping goes straight back to the live pad: trying it is the obvious next thing.
        LaunchedEffect(wizardState.saved) {
            if (wizardState.saved) viewModel.mappingSaved()
        }
        ControllerSetupScreen(
            test = testState,
            wizard = wizardState,
            remap = remapState,
            profileStatus = listOfNotNull(
                state.profileSource?.let(::describeProfileSource),
                if (state.migrationLost > 0) MIGRATION_LOST_NOTE else null,
            ).joinToString("\n").ifEmpty { null },
            actions = remember(viewModel) {
                ControllerSetupActions(
                    onMapAll = { viewModel.mapControls() },
                    onSkip = { viewModel.mappingWizard.skip() },
                    onBack = { viewModel.mappingWizard.back() },
                    onFinishMapping = { viewModel.mappingWizard.finishLeavingRest() },
                    onCancelMapping = { viewModel.cancelMapping() },
                    onPickRow = { viewModel.remapEditor.startPicking(it) },
                    onPick = { viewModel.remapEditor.pick(it) },
                    onCancelPick = { viewModel.remapEditor.cancelPicking() },
                    onClearRemap = { viewModel.remapEditor.clear(it) },
                    onPreset = { viewModel.remapEditor.applyPreset(it) },
                    onResetToDefault = { viewModel.resetToDefault() },
                    onClose = { viewModel.closeControllerSetup() },
                )
            },
        )
        return
    }
    var pickerOpen by remember { mutableStateOf(false) }
    var externalPickerOpen by remember { mutableStateOf(false) }
    var screenHasFocus by remember { mutableStateOf(false) }
    // Initial gamepad focus prefers the first control (the Local Controller card) and falls back to
    // the always-present primary button for when the card isn't focusable (mirror on / busy).
    val topFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()

    // Bridge the Activity's analog-stick handler to this screen's scroll state so the right stick
    // free-scrolls the whole page (header included), independent of which control has focus.
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (wizardPromptChecked) return@LaunchedEffect
        wizardPromptChecked = true
        val graph = com.odininputmirror.data.InputMirrorGraph.of(
            appContext,
            forceDockMode = com.odininputmirror.BuildConfig.FORCE_DOCK_MODE_FOR_DEV,
        )
        val settings = withContext(Dispatchers.IO) {
            graph.settingsRepository.getSettings()
        }
        if (!settings.setupCompleted) {
            wizardOpen = true
        }
    }
    DisposableEffect(context, scrollState) {
        val activity = context.findMainActivity()
        activity?.scrollConsumer = { delta -> scrollState.dispatchRawDelta(delta) }
        onDispose { activity?.scrollConsumer = null }
    }

    // Anchor gamepad focus on the first control, leaving touch mode first. On a touchscreen handheld
    // the window starts in Touch input mode, in which requestFocus() is a silent no-op and the D-pad
    // and stick have no anchor to navigate from until a face button hands focus out.
    val inputModeManager = LocalInputModeManager.current
    val focusManager = LocalFocusManager.current
    // Reports whether a target actually took the focus. The caller needs to know: a request made
    // before the node is placed fails silently, and there is no other way to tell.
    //
    // Back from Settings, the gear is the ONLY anchor until it takes: the user left from there, and any
    // other anchor (this lambda is also run by the window-focus hook and the state effect below)
    // would win the race and drop them at the top card instead.
    val anchorFocus: () -> Boolean = remember(inputModeManager, topFocus, primaryFocus, settingsFocus) {
        {
            inputModeManager.requestInputMode(InputMode.Keyboard)
            if (focusGearOnReturn) {
                runCatching { settingsFocus.requestFocus() }.isSuccess
            } else {
                runCatching { topFocus.requestFocus() }.isSuccess ||
                    runCatching { primaryFocus.requestFocus() }.isSuccess
            }
        }
    }

    // Re-anchor the instant the window gains focus. The launch-time effect below can lose the race
    // when the window isn't focused yet (e.g. while controllers are scanned), so without this the
    // D-pad/stick have no focus to move from until a button press hands it out.
    DisposableEffect(context, anchorFocus) {
        val activity = context.findMainActivity()
        // The Activity hook wants a plain callback; whether the anchor took is only the retry
        // loop's business.
        activity?.onWindowFocused = { anchorFocus() }
        onDispose { activity?.onWindowFocused = null }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Give the gamepad a focus anchor so the D-pad works immediately, retrying across a few frames
    // because the focus node is not necessarily placed on the first pass.
    //
    // Keyed on the editor: coming back from it this whole screen is composed again, and it must take
    // the focus back — the editor's rows are gone and nothing else holds it.
    //
    // The loop stops on OBSERVED focus, not on what requestFocus() reported. That distinction is the
    // whole bug: on the return trip the anchor node exists immediately, so the request "succeeds" on
    // the first frame while the focus goes nowhere, the loop congratulates itself and exits, and the
    // pad is left with nothing to navigate from.
    val editorOpen = wizardState.open || remapState.open || testState.open
    LaunchedEffect(editorOpen, settingsOpen, controllersOpen) {
        if (editorOpen || settingsOpen || controllersOpen) return@LaunchedEffect
        // Let go of the focus before asking for it. Leaving the editor destroys the node that held it,
        // and Compose is then left pointing at something that no longer exists — in that state a fresh
        // requestFocus() is refused outright, which is why the retry loop alone was not enough.
        focusManager.clearFocus(force = true)
        repeat(24) { attempt ->
            if (screenHasFocus) {
                focusGearOnReturn = false
                return@LaunchedEffect
            }
            // Give the gear half the attempts, then fall back to the usual anchors.
            if (attempt == 12) focusGearOnReturn = false
            anchorFocus()
            // Belt and braces: if neither named anchor will take it, ask the focus system for the
            // first thing it can find. Landing somewhere unexpected still beats landing nowhere, which
            // costs the user the whole app until they restart it. Not while the gear is still being
            // given its chance: moving Down from it is exactly the landing at the top card it avoids.
            if (!screenHasFocus && !focusGearOnReturn) focusManager.moveFocus(FocusDirection.Down)
            delay(50)
        }
        focusGearOnReturn = false
    }

    // When a state change disables whatever had focus — toggling the mirror briefly makes the
    // button busy, and starting/stopping it locks the cards and rows — Compose clears focus and
    // the D-pad has nothing to navigate from. Re-anchor to the first available control so gamepad
    // navigation keeps working after every transition.
    LaunchedEffect(state.enabled, state.autoMirrorEnabled, state.busy) {
        anchorFocus()
    }

    // Focus moving up only scrolls far enough to show the focused control, which leaves the header —
    // the app name and the ACTIVE/DOCKED pills — just out of view above the cards. Anything in the top
    // block taking the focus takes the page back to its very top, so the status is always seen there.
    var headingFocused by remember { mutableStateOf(false) }
    var cardsFocused by remember { mutableStateOf(false) }
    LaunchedEffect(headingFocused || cardsFocused) {
        if (headingFocused || cardsFocused) scrollState.animateScrollTo(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.screen)
            // Whether anything at all on this screen holds focus. `hasFocus` covers the whole subtree,
            // so one modifier on the root answers a question no FocusRequester can: requestFocus()
            // reports success as soon as its node exists, which is not the same as the node having
            // taken focus.
            .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().onFocusChanged { headingFocused = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Header(
                    enabled = state.enabled,
                    docked = state.docked,
                    loading = state.loading,
                    modifier = Modifier.weight(1f),
                )
                SettingsGear(onClick = { settingsOpen = true }, focusRequester = settingsFocus)
            }

            Spacer(Modifier.height(20.dp))
            SectionHeader("Status", "Mode, dock, and automatic mirror.")
            Spacer(Modifier.height(10.dp))
            if (!state.loading && state.padMode != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Mode: ${state.padMode}" + if (!state.masterEnabled) " · master off" else "",
                            color = Palette.textSecondary,
                            fontSize = 13.sp,
                        )
                        state.slotSummary.forEach { line ->
                            Text(line, color = Palette.textMuted, fontSize = 12.sp)
                        }
                    }
                    if (state.docked && state.masterEnabled && !state.busy) {
                        SettingsButton("Toggle mode", Palette.surface, { viewModel.togglePadMode() })
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            SettingRow(
                title = "Automatic mirror",
                description = "Start mirroring when docked and assigned pads are present.",
                checked = state.autoMirrorEnabled,
                enabled = !state.busy,
                onCheckedChange = { viewModel.toggleAutoMirrorEnabled(it) },
                modifier = Modifier.focusRequester(topFocus).onFocusChanged { cardsFocused = it.hasFocus },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (state.loading) "Scanning controllers..."
                else if (state.restartWaiting) "Waiting for automatic mirror start..."
                else state.message,
                color = Palette.textMuted,
                fontSize = 12.sp,
            )

            Spacer(Modifier.height(22.dp))
            SectionHeader("Controllers", "Player 1–4 — only listed pads are used after setup.")
            Spacer(Modifier.height(10.dp))
            SettingsButton("Open Controllers", Palette.accentSoft, { controllersOpen = true })
            Spacer(Modifier.height(8.dp))
            SettingsButton("Set up controllers", Palette.surface, { wizardOpen = true })
            if (state.externalDevice?.mappingKey != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull(
                        state.profileSource?.let(::describeProfileSource),
                        if (state.migrationLost > 0) MIGRATION_LOST_NOTE else null,
                    ).joinToString(" · "),
                    color = Palette.textMuted,
                    fontSize = 12.sp,
                )
            }

            Spacer(Modifier.height(22.dp))
            SectionHeader("Gestures", "Live options while mirroring.")
            Spacer(Modifier.height(10.dp))
            SettingRow(
                title = "Home as Back",
                description = "External Home acts as Back",
                checked = state.homeAsBack,
                enabled = !state.busy,
                onCheckedChange = { viewModel.toggleHomeAsBack(it) },
            )
            Spacer(Modifier.height(12.dp))
            SettingRow(
                title = "Select + Start closes app",
                description = "Hold Select and Start for 3 seconds",
                checked = state.comboHoldKillApp,
                enabled = !state.busy,
                onCheckedChange = { viewModel.toggleComboHoldKillApp(it) },
            )
            Spacer(Modifier.height(12.dp))
            SettingRow(
                title = "Virtual mouse",
                description = "Select + R3 to toggle. Stick moves; A/B click; R1 shade.",
                checked = state.virtualMouse,
                enabled = !state.busy,
                onCheckedChange = { viewModel.toggleVirtualMouse(it) },
            )

            Spacer(Modifier.height(22.dp))
            SectionHeader("Dock", "Master switch and pack hooks live under Settings.")
            Spacer(Modifier.height(10.dp))
            Text(
                if (state.masterEnabled) "Master enable is on." else "Master enable is off — supervisor stands down.",
                color = Palette.textSecondary,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))
            SettingsButton("Open Dock settings", Palette.surface, { settingsOpen = true })

            Spacer(Modifier.height(22.dp))
            SectionHeader("Advanced", "Mapping, diagnostics, notifications.")
            Spacer(Modifier.height(10.dp))
            if (state.externalDevice?.mappingKey != null) {
                SettingsButton("Set up controls (mapping)", Palette.surface, { viewModel.openControllerSetup() })
                Spacer(Modifier.height(8.dp))
            }
            SettingsButton(
                if (state.autoMirrorEnabled) "Built-in pad picker (when mirror off)" else "Choose built-in pad",
                Palette.surface,
                {
                    if (!state.busy && !state.autoMirrorEnabled) pickerOpen = true
                },
            )
            Spacer(Modifier.height(8.dp))
            SettingsButton("Notifications & diagnostics", Palette.surface, { settingsOpen = true })
            // Keep primaryFocus in the tree for existing focus restore paths.
            Spacer(
                Modifier
                    .height(1.dp)
                    .focusRequester(primaryFocus),
            )
        }
    }

    if (pickerOpen) {
        ControllerPicker(
            title = "Select internal controller",
            emptyMessage = "No controllers detected. Connect the built-in controller and try again.",
            // Every connected controller except the one currently used as the external source.
            // resolveInternalController applies a manual guid to any connected device, including one
            // that overrides a recognised built-in signature, so the list cannot be only the pads
            // already flagged internal. Matching on path keeps a placeholder external (empty path,
            // favourite away) from hiding a real device. "Automatic (detect)" undoes a wrong pick.
            devices = state.devices.filter { device ->
                val externalPath = state.externalDevice?.path
                externalPath.isNullOrEmpty() || device.path != externalPath
            },
            selectedGuid = state.manualInternalGuid,
            selectInternal = true,
            onSelect = { device ->
                pickerOpen = false
                viewModel.selectInternalController(device?.guid)
            },
            onClose = { pickerOpen = false },
        )
    }

    if (externalPickerOpen) {
        ControllerPicker(
            title = "Select external controller",
            emptyMessage = "No other controllers detected. Connect your controller and try again.",
            // Everything but the built-in pad. A pad that is hidden while mirrored still appears: the
            // device list re-materialises it, so the current source stays pickable.
            devices = state.devices.filter { !it.isInternal && it.path != state.localDevice?.path },
            selectedGuid = state.manualExternalGuid,
            selectedName = state.manualExternalName,
            selectedId = state.manualExternalId,
            onSelect = { device ->
                externalPickerOpen = false
                viewModel.selectExternalController(device)
            },
            onClose = { externalPickerOpen = false },
        )
    }

    if (state.unsupported) {
        UnsupportedDeviceDialog(serviceUnresponsive = state.serviceUnresponsive)
    }
}

private const val MIGRATION_LOST_NOTE = "Part of your old mapping couldn't be carried over. Map again to fix it."
